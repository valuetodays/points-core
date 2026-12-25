package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.application.GrantReceipt;
import io.github.valuetodays.points.marketing.domain.BusinessEvent;

/** Internal fulfillment boundary; all work comes from the persisted selection. */
public interface RewardFulfillmentRepository {
    record Completion(String grantId,String batchId) {}
    record Work(RewardPlanner.Plan plan,Completion completion) {}

    Work begin(BusinessEvent.FactIdentity fact,String campaignId);
    void complete(BusinessEvent.FactIdentity fact,String campaignId,GrantReceipt receipt);
}
