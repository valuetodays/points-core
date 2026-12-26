package io.github.valuetodays.points.recharge.application;

import io.github.valuetodays.points.application.GrantService;
import io.github.valuetodays.points.domain.Quantity;
import io.github.valuetodays.points.domain.DomainException;
import io.github.valuetodays.points.marketing.application.*;
import io.github.valuetodays.points.marketing.domain.*;
import io.github.valuetodays.points.recharge.domain.*;
import java.util.*;

/** Read-only observation of three independent stores; not a distributed snapshot or recovery command. */
public final class RechargeRefundAudit {
    public enum Status { MATCHED, WAITING, ANOMALY }
    public record Finding(Status status,String code,String reference) {}
    public record Report(Status status,boolean responsibilitySettled,PaymentReceipt payment,RechargeOrder order,List<RefundReceipt> refunds,
                         boolean fenceAcknowledged,boolean marketingFenced,PurchaseWork purchaseWork,PurchaseReversal purchase,
                         Quantity purchaseCoreRevoked,List<PersistentRewardAudit.Report> marketing,List<Finding> findings) {
        public Report {
            refunds=List.copyOf(refunds);
            marketing=List.copyOf(marketing);
            findings=List.copyOf(findings);
        }
    }
    private record Local(PaymentReceipt payment,RechargeOrder order,List<RefundReceipt> refunds,RefundReceipt matched,
                         boolean ack,PurchaseWork work,boolean noPossibleSubmit,PurchaseReversal purchase) {}
    private record PurchaseObservation(boolean settled,Quantity revoked) {}
    private final RechargeRepository recharge;
    private final RewardCorrectionRepository marketing;
    private final GrantService core;

    public RechargeRefundAudit(RechargeRepository recharge,RewardCorrectionRepository marketing,GrantService core) {
        this.recharge=Objects.requireNonNull(recharge);
        this.marketing=Objects.requireNonNull(marketing);
        this.core=Objects.requireNonNull(core);
    }

    public Report audit(String paymentId) {
        var local=recharge.read(tx->{
            var payment=tx.paymentById(paymentId).orElse(null);
            var order=payment==null?null:tx.orderById(payment.fact().orderId()).orElse(null);
            var refunds=tx.refundsByPayment(paymentId);
            var matched=refunds.stream().filter(x->x.outcome()==RefundReceipt.Outcome.MATCHED).findFirst().orElse(null);
            var work=tx.purchaseByPayment(paymentId).orElse(null);
            boolean stopped=work!=null && !tx.purchaseActive(paymentId)
                    && (work.state()==PurchaseWork.State.PENDING || tx.purchaseTracked(paymentId));
            return new Local(payment,order,refunds,matched,matched!=null && tx.refundFenceAcknowledged(matched.fact().refundId()),
                    work,stopped,matched==null?null:tx.purchaseReversal(matched.fact().refundId()).orElse(null));
        });
        var findings=new ArrayList<Finding>();
        var fact=new BusinessEvent.FactIdentity(RechargeMarketingBridge.SCHEMA.factDomain(),paymentId);
        var remote=marketing.auditFact(fact);
        var payment=local.payment();
        var order=local.order();
        var refund=local.matched();
        boolean accepted=payment!=null && payment.outcome()==PaymentReceipt.Outcome.ACCEPTED;
        if (payment==null && local.refunds().isEmpty()) {
            anomaly(findings,"PAYMENT_NOT_FOUND",paymentId);
        } else if (!accepted) {
            if (payment==null) {
                waiting(findings,"WAITING_PAYMENT",paymentId);
            } else {
                anomaly(findings,"PAYMENT_NOT_ACCEPTED",paymentId);
            }
        } else if (order==null || !order.price().equals(payment.fact().amount())
                || !Objects.equals(order.paidAt(),payment.receivedAt())
                || payment.fact().occurredAt().isBefore(order.createdAt())
                || !payment.fact().occurredAt().isBefore(order.expiresAt())
                || (order.cancelledAt()!=null && !payment.fact().occurredAt().isBefore(order.cancelledAt()))
                || local.work()==null || !order.accountId().equals(local.work().accountId())
                || !order.points().equals(local.work().points())
                || !("purchase:v1:"+paymentId).equals(local.work().requestId())) {
            anomaly(findings,"PAYMENT_ORDER_PURCHASE_MISMATCH",paymentId);
        }
        for (var receipt:local.refunds()) {
            if (receipt.outcome()==RefundReceipt.Outcome.WAITING_PAYMENT) {
                if (payment!=null) {
                    anomaly(findings,"EARLY_REFUND_UNRESOLVED",receipt.fact().refundId());
                }
            } else if (receipt.outcome()!=RefundReceipt.Outcome.MATCHED) {
                anomaly(findings,"REFUND_"+receipt.outcome(),receipt.fact().refundId());
            } else if (!accepted || !payment.fact().amount().equals(receipt.fact().amount())
                    || receipt.fact().occurredAt().isBefore(payment.fact().occurredAt())) {
                anomaly(findings,"MATCHED_REFUND_MISMATCH",receipt.fact().refundId());
            }
        }
        if (refund==null) {
            waiting(findings,"MATCHED_REFUND_MISSING",paymentId);
            if (remote.fenced()) {
                anomaly(findings,"ORPHAN_MARKETING_FENCE",paymentId);
            }
        } else if (!local.ack()) {
            waiting(findings,"FENCE_ACK_PENDING",paymentId);
        } else if (!remote.fenced()) {
            anomaly(findings,"MARKETING_FENCE_MISSING",paymentId);
        }
        var purchase=auditPurchase(local,findings,paymentId);
        if (remote.original()!=null) {
            if (!accepted || order==null || !sameOriginal(remote.original(),payment,order)) {
                anomaly(findings,"MARKETING_ORIGINAL_MISMATCH",paymentId);
            } else if (!remote.planFrozen()) {
                waiting(findings,"MARKETING_PLAN_NOT_FROZEN",paymentId);
            }
        } else if (remote.planFrozen() || !remote.campaigns().isEmpty()) {
            anomaly(findings,"MARKETING_ORIGINAL_MISSING",paymentId);
        }
        var reports=new ArrayList<PersistentRewardAudit.Report>();
        boolean giftsSettled=remote.original()==null || remote.planFrozen();
        for (var campaign:remote.campaigns()) {
            var report=new PersistentRewardAudit(marketing,core).audit(fact,campaign);
            reports.add(report);
            if (report.status()==PersistentRewardAudit.Status.ANOMALY) {
                for (var finding:report.findings()) {
                    anomaly(findings,"MARKETING_"+finding.code(),finding.reference());
                }
            } else if (report.status()==PersistentRewardAudit.Status.WAITING) {
                waiting(findings,"MARKETING_EXECUTION_PENDING",campaign);
            }
            var selected=report.snapshot().selection();
            boolean canonical=false;
            if (refund!=null && order!=null) {
                var expected=RechargeMarketingReversal.submission(refund,order,fact,campaign);
                var identity=new BusinessEvent.FactIdentity(expected.factDomain(),expected.factId());
                var recorded=report.snapshot().corrections().stream().filter(x->x.fact().equals(identity)).findFirst();
                canonical=recorded.isPresent() && same(recorded.orElseThrow(),"recharge-refund",expected);
                if (recorded.isPresent() && !canonical) {
                    anomaly(findings,"REFUND_CORRECTION_MISMATCH",campaign);
                } else if (!canonical) {
                    waiting(findings,"REFUND_CORRECTION_PENDING",campaign);
                }
            }
            boolean settled=selected!=null && canonical && report.status()==PersistentRewardAudit.Status.MATCHED
                    && (selected.state()==RewardIntakeResult.State.FAILED_FINAL
                        || selected.state()==RewardIntakeResult.State.BUDGET_INSUFFICIENT
                        || (report.grantVerified() && selected.plan().item().quantity().equals(report.coreRevoked())
                            && selected.plan().item().quantity().equals(report.marketingRevoked())));
            giftsSettled &= settled;
        }
        var status=findings.stream().anyMatch(x->x.status()==Status.ANOMALY)?Status.ANOMALY
                :findings.isEmpty()?Status.MATCHED:Status.WAITING;
        return new Report(status,status==Status.MATCHED && refund!=null && local.ack() && remote.fenced()
                && purchase.settled() && giftsSettled,payment,order,local.refunds(),local.ack(),remote.fenced(),
                local.work(),local.purchase(),purchase.revoked(),reports,findings);
    }

    private PurchaseObservation auditPurchase(Local local,List<Finding> findings,String paymentId) {
        var work=local.work();
        var prior=local.purchase();
        if (work==null) {
            return new PurchaseObservation(false,null);
        }
        var request=work.request();
        var found=core.findGrant(request.caller(),request.requestId());
        if (found.isEmpty()) {
            if (work.state()==PurchaseWork.State.SUCCEEDED || (prior!=null && (prior.state()==PurchaseReversal.State.REVOKED
                    || prior.state()==PurchaseReversal.State.WAIT_COORDINATION))) {
                anomaly(findings,"PURCHASE_GRANT_MISSING",paymentId);
            } else if (prior!=null && prior.state()==PurchaseReversal.State.NOT_GRANTED) {
                if (local.matched()!=null && local.noPossibleSubmit()) {
                    return new PurchaseObservation(true,new Quantity(0,work.points().scale()));
                }
                anomaly(findings,"PURCHASE_NEGATIVE_PROOF_MISSING",paymentId);
            } else {
                waiting(findings,"PURCHASE_EXECUTION_PENDING",paymentId);
            }
            return new PurchaseObservation(false,null);
        }
        var grant=found.orElseThrow();
        if (work.state()!=PurchaseWork.State.SUCCEEDED) {
            anomaly(findings,"PURCHASE_GRANT_UNRECORDED",paymentId);
        }
        if (!request.equals(grant.request()) || grant.batches().size()!=1
                || !work.points().equals(grant.batches().getFirst().originalQuantity())
                || (work.state()==PurchaseWork.State.SUCCEEDED && (!grant.id().equals(work.grantId())
                    || !grant.batches().getFirst().id().equals(work.batchId())))) {
            anomaly(findings,"PURCHASE_GRANT_MISMATCH",paymentId);
            return new PurchaseObservation(false,null);
        }
        if (local.matched()==null) {
            return new PurchaseObservation(false,null);
        }
        var refundId=local.matched().fact().refundId();
        var revoke=RechargePurchaseReversal.requestFor(work,grant,refundId);
        var receipt=core.findRevocation(revoke.caller(),revoke.requestId());
        var verified=new Quantity(0,work.points().scale());
        boolean settled=false;
        if (receipt.isPresent()) {
            try {
                RechargePurchaseReversal.verify(revoke,receipt.orElseThrow());
                verified=work.points();
                if (prior==null || prior.state()!=PurchaseReversal.State.REVOKED) {
                    anomaly(findings,"PURCHASE_REVOCATION_UNRECORDED",refundId);
                } else if (!receipt.orElseThrow().id().equals(prior.receiptId())) {
                    anomaly(findings,"PURCHASE_REVOCATION_MISMATCH",refundId);
                } else {
                    settled=true;
                }
            } catch (RechargeException ex) {
                anomaly(findings,"PURCHASE_REVOCATION_MISMATCH",refundId);
            }
        } else if (prior==null || prior.state()==PurchaseReversal.State.WAIT_EXECUTION) {
            waiting(findings,"PURCHASE_REVERSAL_PENDING",refundId);
        } else if (prior.state()==PurchaseReversal.State.REVOKED || prior.state()==PurchaseReversal.State.NOT_GRANTED) {
            anomaly(findings,"PURCHASE_REVERSAL_CONFLICT",refundId);
        } else {
            try {
                RechargePurchaseReversal.verifyShortfall(work,grant,prior.shortfall());
            } catch (RechargeException ex) {
                anomaly(findings,"PURCHASE_SHORTFALL_MISMATCH",refundId);
            }
        }
        Quantity actual=null;
        try {
            var batches=core.revocable(request.caller(),request.accountId(),grant.id()).batches();
            if (batches.size()!=1 || !grant.batches().getFirst().id().equals(batches.getFirst().batchId())) {
                anomaly(findings,"PURCHASE_BATCH_MISMATCH",paymentId);
            } else {
                actual=batches.getFirst().revoked();
                if (!verified.equals(actual)) {
                    anomaly(findings,"PURCHASE_REVOKED_TOTAL_MISMATCH",paymentId);
                }
            }
        } catch (DomainException ex) {
            anomaly(findings,"PURCHASE_BATCH_LOOKUP_FAILED",paymentId);
        }
        return new PurchaseObservation(settled,actual);
    }

    private static boolean sameOriginal(BusinessEvent event,PaymentReceipt payment,RechargeOrder order) {
        var f=payment.fact();
        var amount=f.amount();
        var schema=RechargeMarketingBridge.SCHEMA;
        return same(event,RechargeMarketingBridge.SOURCE,new EventSubmission("recharge:v1:"+f.paymentId(),
                schema.factDomain(),f.paymentId(),schema.eventType(),schema.version(),f.occurredAt(),order.id(),
                RechargeMarketingBridge.beneficiaryKey(order.beneficiary()),order.accountId(),
                Map.of("paid",amount.units(),"currency",amount.currency(),"scale",(long)amount.scale(),"first",payment.first())));
    }
    private static boolean same(BusinessEvent event,String source,EventSubmission expected) {
        return event.message().equals(new BusinessEvent.MessageIdentity(source,expected.eventId()))
                && event.fact().equals(new BusinessEvent.FactIdentity(expected.factDomain(),expected.factId()))
                && event.eventType().equals(expected.eventType()) && event.schemaVersion()==expected.schemaVersion()
                && event.occurredAt().equals(expected.occurredAt()) && event.subjectId().equals(expected.subjectId())
                && event.beneficiaryId().equals(expected.beneficiaryId()) && event.accountId().equals(expected.accountId())
                && event.attributes().equals(expected.attributes());
    }
    private static void anomaly(List<Finding> f,String code,String ref) {
        f.add(new Finding(Status.ANOMALY,code,ref));
    }
    private static void waiting(List<Finding> f,String code,String ref) {
        f.add(new Finding(Status.WAITING,code,ref));
    }
}
