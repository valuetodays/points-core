package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.application.GrantService;
import io.github.valuetodays.points.application.Correction;
import io.github.valuetodays.points.domain.DomainException;
import io.github.valuetodays.points.domain.Quantity;
import io.github.valuetodays.points.marketing.domain.BusinessEvent;
import io.github.valuetodays.points.marketing.domain.EventException;
import java.util.List;
import java.util.ArrayList;
import java.util.Objects;
import static io.github.valuetodays.points.marketing.application.RewardIntakeResult.State.*;

public final class PersistentRewardAudit {
    public enum Status { MATCHED, WAITING, ANOMALY }
    public record Finding(String code,String reference) {}
    public record Report(Status status,RewardCorrectionRepository.AuditSnapshot snapshot,boolean grantVerified,
                         Quantity marketingRevoked,Quantity coreRevoked,List<Finding> findings) {
        public Report {
            findings=List.copyOf(findings);
        }
    }
    private final RewardCorrectionRepository repository;
    private final GrantService core;

    public PersistentRewardAudit(RewardCorrectionRepository repository,GrantService core) {
        this.repository=Objects.requireNonNull(repository);
        this.core=Objects.requireNonNull(core);
    }

    public Report audit(BusinessEvent.FactIdentity fact,String campaignId) {
        var snapshot=repository.auditSnapshot(fact,campaignId);
        var findings=new ArrayList<Finding>();
        var original=snapshot.original();
        boolean corrected=false;
        for (var correction:snapshot.corrections()) {
            if (!fact.domain().equals(correction.attributes().get("originalDomain"))
                    || !fact.factId().equals(correction.attributes().get("originalFact"))
                    || !campaignId.equals(correction.attributes().get("campaign"))
                    || (original!=null && (!original.accountId().equals(correction.accountId())
                    || !original.beneficiaryId().equals(correction.beneficiaryId())))) {
                findings.add(new Finding("CORRECTION_ORIGINAL_MISMATCH",correction.fact().factId()));
            } else {
                corrected=true;
            }
        }
        var selected=snapshot.selection();
        if (selected==null) {
            if (snapshot.completion()!=null || snapshot.full()!=null || !snapshot.partials().isEmpty() || (original==null && snapshot.planFrozen())) {
                findings.add(new Finding("ORPHAN_REWARD_RECORD",campaignId));
            }
            if (original==null && snapshot.corrections().isEmpty()) {
                findings.add(new Finding("ORIGINAL_NOT_FOUND",fact.factId()));
            }
            return report(snapshot,false,null,null,findings,!snapshot.planFrozen());
        }
        var plan=selected.plan();
        var quantity=plan.item().quantity();
        var marketing=confirmedTotal(snapshot,quantity,findings);
        var request=PersistentRewardFulfillment.requestFor(plan);
        if (!corrected && (snapshot.full()!=null || !snapshot.partials().isEmpty())) {
            findings.add(new Finding("CORRECTION_NOT_FOUND",request.requestId()));
        }
        var link=snapshot.completion();
        var grant=core.findGrant(request.caller(),request.requestId());
        if (grant.isEmpty()) {
            if (selected.state()==SUCCEEDED || link!=null || snapshot.full()!=null || !snapshot.partials().isEmpty()) {
                findings.add(new Finding("GRANT_RECEIPT_MISSING",request.requestId()));
            }
            return report(snapshot,false,marketing,null,findings,selected.state()==PENDING || selected.state()==UNKNOWN);
        }
        if (selected.state()!=SUCCEEDED || link==null) {
            findings.add(new Finding(selected.state()==UNKNOWN || selected.state()==SUCCEEDED
                    ?"GRANT_UNRECORDED":"UNEXPECTED_GRANT",request.requestId()));
            return report(snapshot,false,marketing,null,findings,false);
        }
        var receipt=grant.orElseThrow();
        if (!receipt.request().equals(request) || receipt.batches().size()!=1 || !link.grantId().equals(receipt.id())
                || !link.batchId().equals(receipt.batches().getFirst().id())) {
            findings.add(new Finding("GRANT_RECEIPT_MISMATCH",request.requestId()));
            return report(snapshot,false,marketing,null,findings,false);
        }
        long verified=verifyRevocation(PersistentRewardCorrection.fullRequestFor(plan,link),
                snapshot.full()==null?null:snapshot.full().receiptId(),findings);
        for (var partial:snapshot.partials()) {
            if (partial.quantity().scale()!=quantity.scale() || partial.quantity().units()>=quantity.units()) {
                findings.add(new Finding("PARTIAL_QUANTITY_MISMATCH",partial.authorization().factId()));
                continue;
            }
            long units=verifyRevocation(PersistentRewardCorrection.partialRequestFor(partial,plan,link),partial.receiptId(),findings);
            if (units>quantity.units()-verified) {
                findings.add(new Finding("CORE_REVOCATION_TOTAL_MISMATCH",link.batchId()));
            } else {
                verified+=units;
            }
        }
        Quantity actual=null;
        try {
            var batches=core.revocable(request.caller(),request.accountId(),receipt.id()).batches();
            if (batches.size()!=1 || !batches.getFirst().batchId().equals(link.batchId())) {
                findings.add(new Finding("CORE_BATCH_MISMATCH",link.batchId()));
            } else {
                actual=batches.getFirst().revoked();
                if (actual.scale()!=quantity.scale() || actual.units()!=verified) {
                    findings.add(new Finding("CORE_REVOCATION_TOTAL_MISMATCH",link.batchId()));
                }
            }
        } catch (DomainException ex) {
            findings.add(new Finding("CORE_BATCH_LOOKUP_FAILED",link.batchId()));
        }
        boolean waiting=corrected && snapshot.full()==null && snapshot.partials().isEmpty() && verified==0;
        return report(snapshot,true,marketing,actual,findings,waiting);
    }

    private long verifyRevocation(Correction.Revoke request,String recorded,List<Finding> findings) {
        var found=core.findRevocation(request.caller(),request.requestId());
        if (found.isEmpty()) {
            if (recorded!=null) {
                findings.add(new Finding("REVOCATION_RECEIPT_MISSING",request.requestId()));
            }
            return 0;
        }
        var receipt=found.orElseThrow();
        try {
            PersistentRewardCorrection.verifyRevocation(request,receipt);
        } catch (EventException ex) {
            findings.add(new Finding("REVOCATION_RECEIPT_MISMATCH",request.requestId()));
            return 0;
        }
        if (recorded==null) {
            findings.add(new Finding("REVOCATION_UNRECORDED",request.requestId()));
        } else if (!recorded.equals(receipt.id())) {
            findings.add(new Finding("REVOCATION_RECEIPT_MISMATCH",request.requestId()));
        }
        return request.allocations().getFirst().quantity().units();
    }

    private static Quantity confirmedTotal(RewardCorrectionRepository.AuditSnapshot snapshot,Quantity original,List<Finding> findings) {
        long total=snapshot.full()!=null && snapshot.full().receiptId()!=null?original.units():0;
        for (var partial:snapshot.partials()) {
            if (partial.receiptId()!=null) {
                if (partial.quantity().scale()!=original.scale() || partial.quantity().units()>original.units()-total) {
                    findings.add(new Finding("MARKETING_REVOCATION_TOTAL_MISMATCH",partial.authorization().factId()));
                    return null;
                }
                total+=partial.quantity().units();
            }
        }
        return new Quantity(total,original.scale());
    }

    private static Report report(RewardCorrectionRepository.AuditSnapshot snapshot,boolean verified,Quantity marketing,Quantity core,
                                 List<Finding> findings,boolean waiting) {
        return new Report(!findings.isEmpty()?Status.ANOMALY:waiting?Status.WAITING:Status.MATCHED,
                snapshot,verified,marketing,core,findings);
    }
}
