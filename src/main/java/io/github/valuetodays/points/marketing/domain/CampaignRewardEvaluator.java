package io.github.valuetodays.points.marketing.domain;

/** Pure evaluation of a previously selected, immutable published reward configuration. */
public final class CampaignRewardEvaluator {
    public RewardCalculation evaluate(CampaignRevision revision,BusinessEvent event,EventSchema verifiedSchema,int accountScale) {
        throw new UnsupportedOperationException("RED: campaign reward evaluation");
    }
}
