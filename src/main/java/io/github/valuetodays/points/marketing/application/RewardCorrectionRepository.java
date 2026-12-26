package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.BusinessEvent;
import io.github.valuetodays.points.domain.Quantity;
import java.util.List;
import io.github.valuetodays.points.marketing.domain.QualificationDecision;
import io.github.valuetodays.points.marketing.domain.EventReceiptResult;

public interface RewardCorrectionRepository extends RewardFulfillmentRepository {
    /** Fence the original fact and enumerate its already frozen selections. */
    List<String> fenceAndListCampaigns(BusinessEvent.FactIdentity fact);
    EventReceiptResult recordCorrection(BusinessEvent event,BusinessEvent.FactIdentity original,String campaignId);
    record Check(Termination termination,String cancellationBlocker) {}
    Check fenceCorrection(BusinessEvent.FactIdentity fact,String campaignId);
    RewardRevocationResult recordFullRevocation(BusinessEvent.FactIdentity fact,String campaignId,RewardRevocationResult result);
    RewardRevocationResult readFullRevocation(BusinessEvent.FactIdentity fact,String campaignId);
    record PartialAuthorization(BusinessEvent.FactIdentity authorization,BusinessEvent.FactIdentity original,
                                String campaignId,Quantity quantity,String receiptId) {}
    record Responsibility(Quantity original,Quantity revoked,Quantity remaining) {}
    EventReceiptResult recordPartialAuthorization(BusinessEvent event,BusinessEvent.FactIdentity original,String campaignId,Quantity quantity);
    PartialAuthorization partialAuthorization(BusinessEvent.FactIdentity authorization);
    void recordPartialSuccess(BusinessEvent.FactIdentity authorization,String receiptId);
    Responsibility responsibility(BusinessEvent.FactIdentity fact,String campaignId);
    record FullRecord(String receiptId) {}
    record AuditSnapshot(BusinessEvent original,boolean planFrozen,RewardIntakeResult.Selection selection,
                         Completion completion,List<BusinessEvent> corrections,FullRecord full,List<PartialAuthorization> partials) {
        public AuditSnapshot {
            corrections=List.copyOf(corrections);
            partials=List.copyOf(partials);
        }
    }
    record FactAudit(BusinessEvent original,boolean planFrozen,boolean fenced,List<String> campaigns,List<QualificationDecision> decisions) {
        public FactAudit {
            campaigns=List.copyOf(campaigns);
            decisions=List.copyOf(decisions);
        }
    }
    FactAudit auditFact(BusinessEvent.FactIdentity fact);
    AuditSnapshot auditSnapshot(BusinessEvent.FactIdentity fact,String campaignId);
}
