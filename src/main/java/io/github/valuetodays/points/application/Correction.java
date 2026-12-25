package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.*;
import java.time.Instant;
import java.util.*;

/** Refunds refer to one committed consumption effect; revocations refer to one grant. */
public final class Correction {
    private Correction() {}
    public enum OriginalKind { CONSUMPTION, SETTLEMENT }
    public enum Flow { AVAILABLE, EXPIRED, PENDING_REVOKED, AVAILABLE_REVOKED }

    public record Refund(String caller, String requestId, String accountId, OriginalKind originalKind,
                         String originalId, Quantity quantity, SourceRef source) {
        public Refund {
            validate(caller, requestId, accountId, originalId, source);
            if (originalKind == null || quantity == null || quantity.units() == 0) {
                throw new DomainException("INVALID_REFUND_REQUEST");
            }
        }
    }
    public record Revoke(String caller, String requestId, String accountId, String grantId,
                         List<ConsumptionAllocation> allocations, SourceRef source) {
        public Revoke {
            validate(caller, requestId, accountId, grantId, source);
            if (allocations == null || allocations.isEmpty()) {
                throw new DomainException("INVALID_REVOCATION_REQUEST");
            }
            var ids = new HashSet<String>();
            for (var a : allocations) {
                if (a == null || !ids.add(a.batchId())) {
                    throw new DomainException("INVALID_REVOCATION_REQUEST");
                }
            }
            allocations = allocations.stream().sorted(Comparator.comparing(ConsumptionAllocation::batchId)).toList();
        }
    }
    private static void validate(String caller,String requestId,String account,String original,SourceRef source) {
        if (caller == null || caller.isBlank() || requestId == null || requestId.isBlank()
                || account == null || account.isBlank() || original == null || original.isBlank() || source == null) {
            throw new DomainException("INVALID_CORRECTION_REQUEST");
        }
    }
    public record Effect(String batchId, Quantity quantity, Flow flow) {}
    public record RefundReceipt(String id, Refund request, Instant occurredAt, String policyVersion,
                                Quantity availableAfter, Quantity pendingAfter, Quantity frozenAfter,
                                Quantity refundableAfter, List<Effect> effects) {
        public RefundReceipt {
            effects = List.copyOf(effects);
        }
    }
    public record RevokeReceipt(String id, Revoke request, Instant occurredAt, Quantity availableAfter,
                                Quantity pendingAfter, Quantity frozenAfter, List<Effect> effects) {
        public RevokeReceipt {
            effects = List.copyOf(effects);
        }
    }
    public record RefundAllocation(String batchId, Quantity original, Quantity refunded) {
        public Quantity remaining() {
            return original.subtract(refunded);
        }
    }
    public record Refundable(OriginalKind kind, String originalId, String caller, String accountId,
                             String policyVersion, int scale, List<RefundAllocation> allocations) {
        public Refundable {
            allocations = List.copyOf(allocations);
        }
        public Quantity remaining() {
            var total = new Quantity(0,scale);
            for (var a : allocations) {
                total = total.add(a.remaining());
            }
            return total;
        }
    }
    public record Revocable(String batchId, Quantity available, Quantity pending, Quantity frozen,
                            Quantity consumed, Quantity expired, Quantity revoked) {
        public Quantity remaining() {
            return available.add(pending);
        }
    }
    public record Shortfall(String batchId, Quantity requested, Revocable current) {}
    public static final class RevocationRejected extends DomainException {
        private final List<Shortfall> shortfalls;
        public RevocationRejected(List<Shortfall> shortfalls) {
            super("REVOCATION_AMOUNT_EXCEEDED");
            this.shortfalls = List.copyOf(shortfalls);
        }
        public List<Shortfall> shortfalls() {
            return shortfalls;
        }
    }

    public record RevocableView(String grantId, Instant observedAt, List<Revocable> batches) {
        public RevocableView {
            batches = List.copyOf(batches);
        }
    }
}
