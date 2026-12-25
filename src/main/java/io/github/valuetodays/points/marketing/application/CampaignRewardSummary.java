package io.github.valuetodays.points.marketing.application;

import java.util.Map;

/**
 * Committed marketing selections across all campaign revisions, not core account balances.
 * Null maximum/remaining denotes an unlimited budget; succeeded includes subsequently revoked rewards.
 */
public record CampaignRewardSummary(String campaignId,long publishedRevision,int scale,Long maximumUnits,
                                    long occupiedUnits,long succeededUnits,Long remainingUnits,
                                    Map<RewardIntakeResult.State,Long> counts) {
    public CampaignRewardSummary {
        counts=Map.copyOf(counts);
    }
}
