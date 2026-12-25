package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.*;
import java.time.Instant;
import java.util.Objects;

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
}
