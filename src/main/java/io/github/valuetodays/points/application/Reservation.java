package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.*;
import java.time.Instant;
import java.util.List;

/** External reservation contract. All quantities are in the account's exact unit. */
public final class Reservation {
    private Reservation() {}

    public enum Mode { PARTIAL, FINAL, RELEASE }
    public enum EffectKind { SETTLE, RELEASE_AVAILABLE, RELEASE_EXPIRED }

    public record Freeze(String caller, String requestId, String accountId, Quantity quantity,
                         String purpose, SourceRef source, Instant deadline) {
        public Freeze {
            validate(caller, requestId, accountId, quantity, source);
            UsageScope.validatePurpose(purpose);
            if (quantity.units() == 0) {
                throw new DomainException("NON_POSITIVE_RESERVATION");
            }
            if (deadline != null && deadline.getNano() % 1000 != 0) {
                throw new DomainException("INVALID_TIME_PRECISION");
            }
        }
    }

    public record Action(String caller, String requestId, String accountId, String reservationId,
                         Quantity quantity, SourceRef source, Mode mode) {
        public Action {
            validate(caller, requestId, accountId, quantity, source);
            if (reservationId == null || reservationId.isBlank() || mode == null) {
                throw new DomainException("INVALID_RESERVATION_REQUEST");
            }
            if (quantity.units() == 0 && mode != Mode.FINAL) {
                throw new DomainException("NON_POSITIVE_RESERVATION");
            }
        }
        public String operation() {
            return mode == Mode.RELEASE ? "RELEASE" : "SETTLE";
        }
    }

    private static void validate(String caller, String key, String account, Quantity quantity, SourceRef source) {
        if (caller == null || caller.isBlank() || key == null || key.isBlank()
                || account == null || account.isBlank() || quantity == null || source == null) {
            throw new DomainException("INVALID_RESERVATION_REQUEST");
        }
    }

    public record FreezeReceipt(String id, Freeze request, Instant occurredAt, String policyVersion,
                                Quantity availableAfter, Quantity eligibleAfter, Quantity frozenAfter,
                                List<ConsumptionAllocation> allocations) {
        public FreezeReceipt {
            allocations = List.copyOf(allocations);
        }
    }

    public record Effect(String batchId, Quantity quantity, EffectKind kind) {}
    public record Allocation(String batchId, Quantity original, Quantity settled, Quantity released) {
        public Quantity remaining() {
            return original.subtract(settled).subtract(released);
        }
    }
    public record Facts(FreezeReceipt freeze, List<Allocation> allocations) {
        public Facts {
            allocations = List.copyOf(allocations);
        }
        public Quantity settled() {
            return total(true);
        }
        public Quantity released() {
            return total(false);
        }
        private Quantity total(boolean settle) {
            var total = new Quantity(0, freeze.request().quantity().scale());
            for (var a : allocations) {
                total = total.add(settle ? a.settled() : a.released());
            }
            return total;
        }
        public Quantity remaining() {
            return freeze.request().quantity().subtract(settled()).subtract(released());
        }
        public boolean closed() {
            return remaining().units() == 0;
        }
        public boolean overdueAt(Instant now) {
            return !closed() && freeze.request().deadline() != null && !now.isBefore(freeze.request().deadline());
        }
    }

    public record View(Facts facts, Instant observedAt) {
        public boolean overdue() {
            return facts.overdueAt(observedAt);
        }
    }

    public record ActionReceipt(String id, Action request, Instant occurredAt, String policyVersion,
                                Quantity availableAfter, Quantity eligibleAfter, Quantity frozenAfter,
                                Quantity settledAfter, Quantity releasedAfter, Quantity remainingAfter,
                                List<Effect> effects) {
        public ActionReceipt {
            effects = List.copyOf(effects);
        }
    }
}
