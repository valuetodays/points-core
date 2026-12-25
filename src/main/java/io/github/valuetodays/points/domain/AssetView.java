package io.github.valuetodays.points.domain;

import java.time.Instant;
import java.util.Objects;

/** Persistent asset facts; the registration marker is independent of logical expiry. */
public record AssetView(AssetBatch batch, ValidityWindow window, Instant registeredAt) {
    public AssetView {
        Objects.requireNonNull(batch);
        Objects.requireNonNull(window);
        if (registeredAt != null && (window.intent().expiresAt() == null
                || registeredAt.isBefore(window.intent().expiresAt()))) {
            throw new DomainException("INVALID_EXPIRATION");
        }
    }

    public AssetState stateAt(Instant now) {
        return registeredAt != null ? AssetState.EXPIRED : window.stateAt(now);
    }
}
