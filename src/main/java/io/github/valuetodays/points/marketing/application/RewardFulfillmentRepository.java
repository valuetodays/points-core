package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.application.GrantReceipt;
import io.github.valuetodays.points.marketing.domain.BusinessEvent;

/** Internal fulfillment boundary; all work comes from the persisted selection. */
public interface RewardFulfillmentRepository {
    record Completion(String grantId,String batchId) {}
    record Work(RewardPlanner.Plan plan,Completion completion,String attemptId) {}
    record Termination(RewardIntakeResult.State state,RewardPlanner.Plan plan,Completion completion) {}

    Work begin(BusinessEvent.FactIdentity fact,String campaignId);
    /** Load an already-attempted reward or its completed link; never claim a fresh selection. */
    Work resume(BusinessEvent.FactIdentity fact,String campaignId);
    /** Remove only this returned synchronous attempt; no timeout or bulk clearing. */
    void endAttempt(BusinessEvent.FactIdentity fact,String campaignId,String attemptId);
    /** Persist a no-new-submissions fence after checking expiry and all tracked attempts. */
    Termination fenceExpired(BusinessEvent.FactIdentity fact,String campaignId);
    /** Only after an authoritative empty core lookup while the durable fence is in force. */
    RewardIntakeResult.State confirmFencedUngrant(BusinessEvent.FactIdentity fact,String campaignId);
    void complete(BusinessEvent.FactIdentity fact,String campaignId,GrantReceipt receipt);
}
