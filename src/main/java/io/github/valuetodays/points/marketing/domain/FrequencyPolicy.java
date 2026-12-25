package io.github.valuetodays.points.marketing.domain;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.Optional;

/** A single activity frequency constraint, based on the event's local calendar. */
public record FrequencyPolicy(Period period, long maximum, String zoneId) {
    public enum Period { ONCE, DAY, WEEK, MONTH, CAMPAIGN }

    private static final Instant MIN_TIME = fromMicros(Long.MIN_VALUE);
    private static final Instant MAX_TIME = fromMicros(Long.MAX_VALUE);

    public FrequencyPolicy {
        if (zoneId == null) {
            zoneId = "UTC";
        }
        if (period == null || maximum <= 0 || period == Period.ONCE && maximum != 1
                || !ZoneId.getAvailableZoneIds().contains(zoneId) && !"UTC".equals(zoneId)) {
            throw new CampaignException("INVALID_FREQUENCY_POLICY");
        }
    }

    /** No local date is required for the lifetime ONCE and CAMPAIGN constraints. */
    public Optional<LocalDate> bucketStart(Instant occurredAt) {
        requireEventTime(occurredAt);
        if (period == Period.ONCE || period == Period.CAMPAIGN) {
            return Optional.empty();
        }
        var date = occurredAt.atZone(ZoneId.of(zoneId)).toLocalDate();
        return Optional.of(switch (period) {
            case DAY -> date;
            case WEEK -> date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case MONTH -> date.withDayOfMonth(1);
            case ONCE, CAMPAIGN -> throw new IllegalStateException("Lifetime period has no local date");
        });
    }

    static void requireEventTime(Instant at) {
        if (at == null || at.getNano() % 1_000 != 0 || at.isBefore(MIN_TIME) || at.isAfter(MAX_TIME)) {
            throw new EventException("INVALID_FREQUENCY_TIME");
        }
    }

    private static Instant fromMicros(long micros) {
        return Instant.ofEpochSecond(Math.floorDiv(micros,1_000_000L),
                Math.floorMod(micros,1_000_000L)*1_000L);
    }
}
