package io.github.valuetodays.points.domain;

import java.time.Instant;

/** Null start means immediately at processing time; null end means permanent. */
public record ValidityIntent(Instant requestedStart, Instant expiresAt) {
    public static final ValidityIntent IMMEDIATE_PERMANENT = new ValidityIntent(null, null);

    public ValidityIntent {
        requireMicroseconds(requestedStart);
        requireMicroseconds(expiresAt);
    }

    private static void requireMicroseconds(Instant value) {
        if (value != null && value.getNano() % 1000 != 0) {
            throw new DomainException("INVALID_TIME_PRECISION");
        }
    }

    public ValidityWindow resolve(Instant now) {
        Instant start = requestedStart == null || requestedStart.isBefore(now) ? now : requestedStart;
        if (expiresAt != null && !expiresAt.isAfter(start)) {
            throw new DomainException("INVALID_VALIDITY");
        }
        return new ValidityWindow(this, start);
    }
}
