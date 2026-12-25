package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.BusinessEvent;
import io.github.valuetodays.points.marketing.domain.EventReceiptResult;

public interface RewardCorrectionRepository extends RewardFulfillmentRepository {
    EventReceiptResult recordCorrection(BusinessEvent event,BusinessEvent.FactIdentity original,String campaignId);
    record Check(Termination termination,String cancellationBlocker) {}
    Check fenceCorrection(BusinessEvent.FactIdentity fact,String campaignId);
    RewardRevocationResult recordFullRevocation(BusinessEvent.FactIdentity fact,String campaignId,RewardRevocationResult result);
    RewardRevocationResult readFullRevocation(BusinessEvent.FactIdentity fact,String campaignId);
}
