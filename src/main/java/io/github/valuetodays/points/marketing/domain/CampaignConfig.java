package io.github.valuetodays.points.marketing.domain;

import java.time.Instant;

/** Fixed reward draft with an optional schema-bound condition. */
public record CampaignConfig(String eventType, Long fixedRewardUnits, int scale,
                             Instant startsAt, Instant endsAt, EventSchema ruleSchema, Condition condition) {
    public CampaignConfig(String eventType, Long fixedRewardUnits, int scale, Instant startsAt, Instant endsAt) {
        this(eventType, fixedRewardUnits, scale, startsAt, endsAt, null, null);
    }
}
