package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.*;
import java.time.Instant;
import java.util.Objects;
import java.util.List;

/** Business-facing account lifecycle contracts, separate from quantity transactions. */
public final class AccountLifecycle {
    private AccountLifecycle() {}

    public record Open(String caller, String requestId, String accountId, OwnerRef owner, int scale, SourceRef source) {
        public Open {
            if (caller == null || caller.isBlank() || requestId == null || requestId.isBlank() || source == null) {
                throw new DomainException("INVALID_ACCOUNT_REQUEST");
            }
            new PointsAccount(accountId, owner, scale);
        }
    }

    /** Null openedAt identifies pre-lifecycle accounts, not a fabricated timestamp. */
    public record View(PointsAccount account, long revision, Instant openedAt) {
        public View {
            Objects.requireNonNull(account);
            if (revision < 0) {
                throw new DomainException("INVALID_ACCOUNT_REVISION");
            }
        }
    }

    public record OpenReceipt(String id, Open request, Instant occurredAt) {
        public OpenReceipt {
            Objects.requireNonNull(id);
            Objects.requireNonNull(request);
            Objects.requireNonNull(occurredAt);
        }
        public View account() {
            return new View(new PointsAccount(request.accountId(), request.owner(), request.scale()), 0, occurredAt);
        }
    }

    public record Transition(String caller,String requestId,String accountId,AccountAction action,
                             long expectedRevision,SourceRef source,String reason) {
        public Transition {
            if (caller==null || caller.isBlank() || requestId==null || requestId.isBlank()
                    || accountId==null || accountId.isBlank() || action==null || source==null || reason==null || reason.isBlank()) {
                throw new DomainException("INVALID_ACCOUNT_REQUEST");
            }
            if (expectedRevision<0) {
                throw new DomainException("INVALID_ACCOUNT_REVISION");
            }
        }
    }

    public enum CloseReason { AVAILABLE, PENDING, FROZEN, UNREGISTERED_EXPIRATION, REFUNDABLE, LEDGER_INCONSISTENT }

    /** Quantity belongs to one batch or original, never a historical aggregate. */
    public record CloseBlocker(CloseReason reason,Ledger.Ref transaction,String batchId,Quantity quantity,String detail) {}

    public static final class CloseRejected extends DomainException {
        private final List<CloseBlocker> blockers;
        public CloseRejected(List<CloseBlocker> blockers) {
            super("ACCOUNT_CLOSE_BLOCKED");
            this.blockers=List.copyOf(blockers);
        }
        public List<CloseBlocker> blockers() {
            return blockers;
        }
    }

    public record TransitionReceipt(String id,Transition request,Instant occurredAt,
                                    AccountStatus before,AccountStatus after,long revision) {
        public TransitionReceipt {
            Objects.requireNonNull(id);
            Objects.requireNonNull(request);
            Objects.requireNonNull(occurredAt);
            Objects.requireNonNull(before);
            Objects.requireNonNull(after);
            if (revision<=0) {
                throw new DomainException("INVALID_ACCOUNT_REVISION");
            }
        }
    }
}
