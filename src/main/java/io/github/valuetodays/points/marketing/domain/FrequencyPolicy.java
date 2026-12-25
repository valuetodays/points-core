package io.github.valuetodays.points.marketing.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

/** A single activity frequency constraint. */
public record FrequencyPolicy(Period period, long maximum, String zoneId) {
    public enum Period { ONCE, DAY, WEEK, MONTH, CAMPAIGN }

    public Optional<LocalDate> bucketStart(Instant occurredAt) {
        throw new UnsupportedOperationException("MKT-03A1 RED");
    }
}
