package io.github.valuetodays.points.marketing.domain;

/** Pure evaluation of a previously selected, immutable published reward configuration. */
public final class CampaignRewardEvaluator {
    public RewardCalculation evaluate(CampaignRevision revision,BusinessEvent event,EventSchema verifiedSchema,int accountScale) {
        if (revision==null) {
            throw new CampaignException("INVALID_REWARD_POLICY");
        }
        var config=revision.config();
        var policy=config.rewardPolicy();
        var paid=config.paymentBinding()==null?null:config.paymentBinding().extract(event,verifiedSchema);
        return new RewardCalculator().calculate(policy,paid,accountScale);
    }
}
