package io.github.valuetodays.points.marketing.domain;

import java.time.Instant;
import java.util.List;
import java.util.Comparator;

/** Reward draft with an optional schema-bound condition and trusted proportional payment mapping. */
public record CampaignConfig(String eventType, Long fixedRewardUnits, int scale,
                             Instant startsAt, Instant endsAt, EventSchema ruleSchema, Condition condition,
                             List<FrequencyPolicy> frequencyPolicies,
                             RewardPolicy.Proportional proportionalReward, PaymentFactBinding paymentBinding, RewardSettings rewardSettings,
                             Long budgetMaximumUnits) {
    public CampaignConfig {
        if (frequencyPolicies == null || frequencyPolicies.stream().anyMatch(java.util.Objects::isNull)) {
            throw new CampaignException("INVALID_FREQUENCY_POLICY");
        }
        frequencyPolicies = frequencyPolicies.stream()
                .sorted(Comparator.comparing(FrequencyPolicy::period)).toList();
    }

    public CampaignConfig(String eventType, Long fixedRewardUnits, int scale, Instant startsAt, Instant endsAt,
                          EventSchema ruleSchema, Condition condition, List<FrequencyPolicy> frequencyPolicies,
                          RewardPolicy.Proportional proportionalReward, PaymentFactBinding paymentBinding,
                          RewardSettings rewardSettings) {
        this(eventType,fixedRewardUnits,scale,startsAt,endsAt,ruleSchema,condition,frequencyPolicies,
                proportionalReward,paymentBinding,rewardSettings,null);
    }

    public CampaignConfig(String eventType, Long fixedRewardUnits, int scale, Instant startsAt, Instant endsAt,
                          EventSchema ruleSchema, Condition condition, List<FrequencyPolicy> frequencyPolicies,
                          RewardPolicy.Proportional proportionalReward, PaymentFactBinding paymentBinding) {
        this(eventType,fixedRewardUnits,scale,startsAt,endsAt,ruleSchema,condition,frequencyPolicies,
                proportionalReward,paymentBinding,null);
    }

    public CampaignConfig(String eventType, Long fixedRewardUnits, int scale, Instant startsAt, Instant endsAt,
                          EventSchema ruleSchema, Condition condition, List<FrequencyPolicy> frequencyPolicies) {
        this(eventType,fixedRewardUnits,scale,startsAt,endsAt,ruleSchema,condition,frequencyPolicies,null,null);
    }

    public RewardPolicy rewardPolicy() {
        if (proportionalReward != null && fixedRewardUnits == null && paymentBinding != null
                && proportionalReward.pointsScale() == scale) {
            return proportionalReward;
        }
        if (proportionalReward == null && paymentBinding == null && fixedRewardUnits != null) {
            return new RewardPolicy.Fixed(fixedRewardUnits,scale);
        }
        throw new CampaignException("INVALID_REWARD_POLICY");
    }

    public CampaignConfig(String eventType, Long fixedRewardUnits, int scale, Instant startsAt, Instant endsAt,
                          EventSchema ruleSchema, Condition condition) {
        this(eventType, fixedRewardUnits, scale, startsAt, endsAt, ruleSchema, condition, List.of());
    }
    public CampaignConfig(String eventType, Long fixedRewardUnits, int scale, Instant startsAt, Instant endsAt) {
        this(eventType, fixedRewardUnits, scale, startsAt, endsAt, null, null);
    }
}
