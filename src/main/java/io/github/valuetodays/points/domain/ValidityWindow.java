package io.github.valuetodays.points.domain;

import java.time.Instant;
import java.util.Objects;

/** Persisted original timing intent and resolved effective instant. */
public record ValidityWindow(ValidityIntent intent, Instant effectiveAt) {
    public ValidityWindow {
        Objects.requireNonNull(intent);
        Objects.requireNonNull(effectiveAt);
        if (intent.expiresAt() != null && !intent.expiresAt().isAfter(effectiveAt)) {
            throw new DomainException("INVALID_VALIDITY");
        }
        if (intent.requestedStart() != null && effectiveAt.isBefore(intent.requestedStart())) {
            throw new DomainException("INVALID_VALIDITY");
        }
    }

    public AssetState stateAt(Instant now) {
        if (now.isBefore(effectiveAt)) {
            return AssetState.PENDING;
        }
        if (intent.expiresAt() != null && !now.isBefore(intent.expiresAt())) {
            return AssetState.EXPIRED;
        }
        return AssetState.AVAILABLE;
    }
}
