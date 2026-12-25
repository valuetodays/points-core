package io.github.valuetodays.points.domain;

import java.time.Instant;
import java.util.Objects;

/** Immutable grant facts plus quantities derived from appended consumption and expiry entries. */
public record AssetView(AssetBatch batch, ValidityWindow window, UsageScope scope, String grantId,
                        Instant grantedAt, int grantOrdinal, Quantity consumed,
                        Instant registeredAt, Quantity registeredExpired) {
    public AssetView {
        Objects.requireNonNull(batch);
        Objects.requireNonNull(window);
        Objects.requireNonNull(scope);
        Objects.requireNonNull(grantedAt);
        Identity.require(grantId);
        if (grantOrdinal < 0) {
            throw new DomainException("INVALID_GRANT_ORDINAL");
        }
        Quantity remaining = batch.originalQuantity().subtract(consumed);
        remaining.subtract(registeredExpired);
        if (registeredAt == null) {
            if (registeredExpired.units() != 0) {
                throw new DomainException("INVALID_EXPIRATION");
            }
        } else if (window.intent().expiresAt() == null || registeredAt.isBefore(window.intent().expiresAt())
                || registeredExpired.units() == 0 || !remaining.equals(registeredExpired)) {
            throw new DomainException("INVALID_EXPIRATION");
        }
    }

    public Quantity remaining() {
        return batch.originalQuantity().subtract(consumed);
    }

    public AssetState stateAt(Instant now) {
        return registeredAt != null ? AssetState.EXPIRED : window.stateAt(now);
    }

    public Quantity quantityAt(AssetState state, Instant now) {
        return stateAt(now) == state ? remaining() : new Quantity(0, batch.originalQuantity().scale());
    }

    public boolean eligibleAt(String purpose, Instant now) {
        return stateAt(now) == AssetState.AVAILABLE && remaining().units() > 0 && scope.matches(purpose);
    }
}
