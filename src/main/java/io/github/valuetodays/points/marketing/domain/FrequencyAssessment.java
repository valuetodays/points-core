package io.github.valuetodays.points.marketing.domain;

import java.time.LocalDate;
import java.util.Optional;

/** Advisory pure result; not a durable occupation or authorization to grant. */
public record FrequencyAssessment(FrequencyPolicy.Period period, Optional<LocalDate> bucketStart,
                                  long used, long maximum) {
    public FrequencyAssessment {
        if (period == null || bucketStart == null || maximum <= 0 || used < 0
                || bucketStart.isEmpty() != (period == FrequencyPolicy.Period.ONCE || period == FrequencyPolicy.Period.CAMPAIGN)) {
            throw new IllegalArgumentException("Invalid frequency assessment");
        }
    }

    public boolean available() {
        return used < maximum;
    }

    public long remaining() {
        return Math.max(0, maximum - used);
    }
}
