package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.application.GrantItem;
import io.github.valuetodays.points.marketing.domain.*;
import java.util.List;

/** Pure candidate planning. No reservation, persistence or actual grant. */
public final class RewardPlanner {
    public record Plan(BusinessEvent.FactIdentity fact,String beneficiaryId,String accountId,
                       String campaignId,long revision,GrantItem item) {}

    public List<Plan> plan(QualificationResult qualification,EventSchema verifiedSchema,List<Campaign> campaigns,
                           int accountScale,List<FrequencyParticipation> history) {
        throw new UnsupportedOperationException("Reward planning not implemented");
    }
}
