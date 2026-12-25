package io.github.valuetodays.points.marketing.domain;

import java.time.Instant;
import java.util.List;

/** Fixed reward draft with an optional schema-bound condition. */
public record CampaignConfig(String eventType, Long fixedRewardUnits, int scale,
                             Instant startsAt, Instant endsAt, EventSchema ruleSchema, Condition condition,
                             List<FrequencyPolicy> frequencyPolicies) {
    public CampaignConfig(String eventType, Long fixedRewardUnits, int scale, Instant startsAt, Instant endsAt,
                          EventSchema ruleSchema, Condition condition) {
        this(eventType, fixedRewardUnits, scale, startsAt, endsAt, ruleSchema, condition, List.of());
    }
    public CampaignConfig(String eventType, Long fixedRewardUnits, int scale, Instant startsAt, Instant endsAt) {
        this(eventType, fixedRewardUnits, scale, startsAt, endsAt, null, null);
    }
}
