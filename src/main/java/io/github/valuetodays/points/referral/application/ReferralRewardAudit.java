package io.github.valuetodays.points.referral.application;

import io.github.valuetodays.points.application.GrantService;
import io.github.valuetodays.points.domain.Quantity;
import io.github.valuetodays.points.marketing.application.*;
import io.github.valuetodays.points.marketing.domain.*;
import io.github.valuetodays.points.recharge.application.RechargeRepository;
import io.github.valuetodays.points.recharge.domain.*;
import io.github.valuetodays.points.referral.domain.*;
import io.github.valuetodays.points.referral.domain.RegistrationQualification.Role;
import java.util.*;

/** Single-trigger read-only observations of independent databases; never an authorization or repair. */
public final class ReferralRewardAudit {
    public enum Status { MATCHED, WAITING, ANOMALY }
    public enum Intake { NOT_RECEIVED, UNFROZEN, NO_ACTIVITY, NOT_SELECTED, SELECTED }
    public record Finding(Status status,String code,String reference) {}
    public record CampaignReport(String campaignId,PersistentRewardAudit.Report audit,
                                 Quantity remaining,boolean responsibilitySettled) {}
    public record RoleReport(Role role,BusinessEvent.FactIdentity fact,Intake intake,Status status,
                             BusinessEvent original,boolean fenced,List<QualificationDecision> decisions,
                             List<CampaignReport> campaigns,boolean responsibilitySettled,List<Finding> findings) {
        public RoleReport {
            decisions=List.copyOf(decisions);
            campaigns=List.copyOf(campaigns);
            findings=List.copyOf(findings);
        }
    }
    public record RegistrationReport(Status status,RegistrationReceipt registration,RegistrationQualification qualification,
                                     List<RoleReport> roles,List<Finding> findings) {
        public RegistrationReport {
            roles=List.copyOf(roles);
            findings=List.copyOf(findings);
        }
    }
    public record PaymentReport(Status status,boolean refundResponsibilitySettled,RegistrationReceipt registration,
                                FirstRechargeQualificationService.Result firstRecharge,PaymentReceipt payment,RechargeOrder order,
                                List<RefundReceipt> refunds,boolean fenceAcknowledged,ReferralRefundFence.Status fences,
                                List<RoleReport> roles,List<Finding> findings) {
        public PaymentReport {
            refunds=List.copyOf(refunds);
            roles=List.copyOf(roles);
            findings=List.copyOf(findings);
        }
    }
    private record RegistrationLocal(RegistrationReceipt receipt,RegistrationQualification qualification) {}
    private record PaymentLocal(PaymentReceipt payment,RechargeOrder order,List<RefundReceipt> refunds,RefundReceipt matched,boolean ack) {}
    private final RegistrationRepository referral;
    private final RechargeRepository recharge;
    private final RewardCorrectionRepository marketing;
    private final GrantService core;

    public ReferralRewardAudit(RegistrationRepository referral,RechargeRepository recharge,RewardCorrectionRepository marketing,GrantService core) {
        this.referral=Objects.requireNonNull(referral);
        this.recharge=Objects.requireNonNull(recharge);
        this.marketing=Objects.requireNonNull(marketing);
        this.core=Objects.requireNonNull(core);
    }

    public RegistrationReport registration(String id) {
        requireId(id);
        var local=referral.read(tx->{
            var receipt=tx.byId(id);
            var q=receipt!=null && tx.hasRegistrationQualification(id)
                    ?new RegistrationQualification(receipt.fact(),receipt.inviterRegistration()):null;
            return new RegistrationLocal(receipt,q);
        });
        var findings=new ArrayList<Finding>();
        if (local.receipt()==null) {
            anomaly(findings,"REGISTRATION_NOT_FOUND",id);
        } else if (local.receipt().outcome()==RegistrationReceipt.Outcome.WAIT_INVITER
                || local.receipt().outcome()==RegistrationReceipt.Outcome.BOUND && local.qualification()==null) {
            waiting(findings,"REGISTRATION_QUALIFICATION_PENDING",id);
        }
        var roles=new ArrayList<RoleReport>();
        for (var role:Role.values()) {
            var fact=new BusinessEvent.FactIdentity(RegistrationQualification.FACT_DOMAIN,role.name()+":"+id);
            var expected=local.qualification()==null?null:ReferralMarketingBridge.expectedRegistration(local.qualification(),role);
            roles.add(role(role,fact,expected,null,false));
        }
        return new RegistrationReport(status(findings,roles),local.receipt(),local.qualification(),roles,findings);
    }

    public PaymentReport payment(String id) {
        requireId(id);
        var local=recharge.read(tx->{
            var payment=tx.paymentById(id).orElse(null);
            var order=payment==null?null:tx.orderById(payment.fact().orderId()).orElse(null);
            var refunds=tx.refundsByPayment(id);
            var matched=refunds.stream().filter(r->r.outcome()==RefundReceipt.Outcome.MATCHED).findFirst().orElse(null);
            return new PaymentLocal(payment,order,refunds,matched,matched!=null && tx.refundFenceAcknowledged(matched.fact().refundId()));
        });
        var findings=new ArrayList<Finding>();
        var p=local.payment();
        var refund=local.matched();
        boolean accepted=p!=null && p.outcome()==PaymentReceipt.Outcome.ACCEPTED;
        if (p==null) {
            if (local.refunds().isEmpty()) {
                anomaly(findings,"PAYMENT_NOT_FOUND",id);
            } else {
                waiting(findings,"WAITING_PAYMENT",id);
            }
        } else if (!accepted) {
            anomaly(findings,"PAYMENT_NOT_ACCEPTED",id);
        } else if (local.order()==null || !local.order().price().equals(p.fact().amount())
                || !Objects.equals(local.order().paidAt(),p.receivedAt())
                || p.fact().occurredAt().isBefore(local.order().createdAt())
                || !p.fact().occurredAt().isBefore(local.order().expiresAt())
                || local.order().cancelledAt()!=null && !p.fact().occurredAt().isBefore(local.order().cancelledAt())) {
            anomaly(findings,"PAYMENT_ORDER_MISMATCH",id);
        }
        for (var r:local.refunds()) {
            if (r.outcome()==RefundReceipt.Outcome.WAITING_PAYMENT) {
                if (p!=null) {
                    anomaly(findings,"EARLY_REFUND_UNRESOLVED",r.fact().refundId());
                }
            } else if (r.outcome()!=RefundReceipt.Outcome.MATCHED) {
                anomaly(findings,"REFUND_"+r.outcome(),r.fact().refundId());
            } else if (!accepted || !p.fact().amount().equals(r.fact().amount()) || r.fact().occurredAt().isBefore(p.fact().occurredAt())) {
                anomaly(findings,"MATCHED_REFUND_MISMATCH",r.fact().refundId());
            }
        }
        var registration=local.order()==null?null:referral.read(tx->tx.byOwner(local.order().beneficiary()));
        FirstRechargeQualificationService.Result observed=null;
        if (p!=null && (!accepted || local.order()!=null)) {
            try {
                observed=new FirstRechargeQualificationService(referral,recharge).find(id).orElse(null);
            } catch (ReferralException ex) {
                anomaly(findings,"FIRST_RECHARGE_"+ex.code(),id);
            }
        }
        if (accepted && p.first() && refund==null && (observed==null ||
                observed.outcome()==FirstRechargeObservation.Outcome.WAIT_REGISTRATION || observed.outcome()==FirstRechargeObservation.Outcome.WAIT_INVITER)) {
            waiting(findings,"FIRST_RECHARGE_QUALIFICATION_PENDING",id);
        }
        var q=observed==null?null:observed.qualification();
        if (q!=null && (!accepted || !p.first() || registration==null || !registration.fact().equals(q.relation().invitee())
                || !Objects.equals(registration.inviterRegistration(),q.relation().inviter()) || !q.payment().equals(p.fact()))) {
            anomaly(findings,"FIRST_RECHARGE_QUALIFICATION_MISMATCH",id);
        }
        var identities=ReferralRefundFence.facts(id);
        var fences=new ReferralRefundFence(marketing).status(id);
        if (refund==null && (fences.payment() || fences.inviter() || fences.invitee())) {
            anomaly(findings,"ORPHAN_REFUND_FENCE",id);
        } else if (refund!=null) {
            if (!local.ack()) {
                waiting(findings,"REFUND_FENCE_ACK_PENDING",id);
            }
            if (!fences.complete()) {
                if (local.ack()) {
                    anomaly(findings,"REFERRAL_REFUND_FENCE_MISSING",id);
                } else {
                    waiting(findings,"REFERRAL_REFUND_FENCE_PENDING",id);
                }
            }
        }
        var barrier=refund!=null && accepted && refund.fact().paymentId().equals(id)
                && p.fact().amount().equals(refund.fact().amount()) && !refund.fact().occurredAt().isBefore(p.fact().occurredAt())
                && local.ack() && fences.complete();
        var roles=new ArrayList<RoleReport>();
        for (var role:Role.values()) {
            var expected=q==null?null:ReferralMarketingBridge.expectedFirstRecharge(q,role);
            roles.add(role(role,identities.get(role==Role.INVITER?1:2),expected,refund,barrier));
        }
        var status=status(findings,roles);
        return new PaymentReport(status,status==Status.MATCHED && barrier && roles.stream().allMatch(RoleReport::responsibilitySettled),
                registration,observed,p,local.order(),local.refunds(),local.ack(),fences,roles,findings);
    }

    private RoleReport role(Role role,BusinessEvent.FactIdentity fact,EventSubmission expected,RefundReceipt refund,boolean barrier) {
        var remote=marketing.auditFact(fact);
        var original=remote.original();
        var findings=new ArrayList<Finding>();
        boolean originalMatches=original!=null && expected!=null && same(original,ReferralMarketingBridge.SOURCE,expected);
        if (original!=null && !originalMatches) {
            anomaly(findings,"REFERRAL_MARKETING_ORIGINAL_MISMATCH",fact.factId());
        }
        if (original==null && (remote.planFrozen() || !remote.campaigns().isEmpty())) {
            anomaly(findings,"MARKETING_ORIGINAL_MISSING",fact.factId());
        }
        var intake=original==null?Intake.NOT_RECEIVED:!remote.planFrozen()?Intake.UNFROZEN:
                !remote.campaigns().isEmpty()?Intake.SELECTED:remote.decisions().isEmpty()?Intake.NO_ACTIVITY:Intake.NOT_SELECTED;
        if (intake==Intake.UNFROZEN || intake==Intake.NOT_RECEIVED && expected!=null && refund==null) {
            waiting(findings,"MARKETING_INTAKE_PENDING",fact.factId());
        }
        var campaigns=new ArrayList<CampaignReport>();
        boolean settled=barrier && remote.fenced() && (original==null || remote.planFrozen());
        for (var campaign:remote.campaigns()) {
            var report=new PersistentRewardAudit(marketing,core).audit(fact,campaign);
            for (var finding:report.findings()) {
                anomaly(findings,"MARKETING_"+finding.code(),finding.reference());
            }
            if (report.status()==PersistentRewardAudit.Status.WAITING) {
                waiting(findings,"MARKETING_EXECUTION_PENDING",campaign);
            }
            var selected=report.snapshot().selection();
            boolean planMatches=selected!=null && originalMatches && Objects.equals(original,report.snapshot().original())
                    && fact.equals(selected.plan().fact()) && campaign.equals(selected.plan().campaignId())
                    && original.accountId().equals(selected.plan().accountId()) && original.beneficiaryId().equals(selected.plan().beneficiaryId())
                    && remote.decisions().stream().anyMatch(d->campaign.equals(d.campaignId())
                            && d.outcome()==QualificationDecision.Outcome.QUALIFIED && Objects.equals(d.eventRevision(),selected.plan().revision()));
            if (selected==null) {
                anomaly(findings,"REWARD_SELECTION_MISSING",campaign);
            } else if (!planMatches) {
                anomaly(findings,"REWARD_PLAN_MISMATCH",campaign);
            }
            boolean canonical=false;
            if (refund!=null && original!=null) {
                var correction=ReferralRefundReversal.submission(refund,original,campaign);
                var stored=report.snapshot().corrections().stream().filter(c->c.fact().equals(
                        new BusinessEvent.FactIdentity(correction.factDomain(),correction.factId()))).findFirst();
                canonical=stored.isPresent() && same(stored.orElseThrow(),ReferralRefundReversal.SOURCE,correction);
                if (stored.isPresent() && !canonical) {
                    anomaly(findings,"REFUND_CORRECTION_MISMATCH",campaign);
                } else if (!canonical) {
                    waiting(findings,"REFUND_CORRECTION_PENDING",campaign);
                }
            }
            if (refund==null && report.snapshot().corrections().stream().anyMatch(c->ReferralRefundReversal.SOURCE.equals(c.message().source()))) {
                anomaly(findings,"ORPHAN_REFUND_CORRECTION",campaign);
            }
            Quantity remaining=null;
            boolean done=false;
            if (refund!=null && selected!=null && report.status()!=PersistentRewardAudit.Status.ANOMALY) {
                var state=selected.state();
                var amount=selected.plan().item().quantity();
                if (report.grantVerified() && report.coreRevoked()!=null && report.marketingRevoked()!=null
                        && report.coreRevoked().equals(report.marketingRevoked())) {
                    remaining=new Quantity(amount.units()-report.coreRevoked().units(),amount.scale());
                }
                done=barrier && remote.fenced() && canonical && planMatches && report.status()==PersistentRewardAudit.Status.MATCHED
                        && (state==RewardIntakeResult.State.FAILED_FINAL || state==RewardIntakeResult.State.BUDGET_INSUFFICIENT
                            || remaining!=null && remaining.units()==0);
                if (!done) {
                    waiting(findings,"REFUND_RESPONSIBILITY_PENDING",campaign);
                }
            }
            settled &= done;
            campaigns.add(new CampaignReport(campaign,report,remaining,done));
        }
        var status=status(findings,List.of());
        return new RoleReport(role,fact,intake,status,original,remote.fenced(),remote.decisions(),campaigns,
                settled && status==Status.MATCHED,findings);
    }

    private static boolean same(BusinessEvent event,String source,EventSubmission expected) {
        return event.message().equals(new BusinessEvent.MessageIdentity(source,expected.eventId()))
                && event.fact().equals(new BusinessEvent.FactIdentity(expected.factDomain(),expected.factId()))
                && event.eventType().equals(expected.eventType()) && event.schemaVersion()==expected.schemaVersion()
                && event.occurredAt().equals(expected.occurredAt()) && event.subjectId().equals(expected.subjectId())
                && event.beneficiaryId().equals(expected.beneficiaryId()) && event.accountId().equals(expected.accountId())
                && event.attributes().equals(expected.attributes());
    }
    private static Status status(List<Finding> findings,List<RoleReport> roles) {
        if (findings.stream().anyMatch(f->f.status()==Status.ANOMALY) || roles.stream().anyMatch(r->r.status()==Status.ANOMALY)) {
            return Status.ANOMALY;
        }
        return findings.isEmpty() && roles.stream().allMatch(r->r.status()==Status.MATCHED)?Status.MATCHED:Status.WAITING;
    }
    private static void requireId(String id) {
        if (id==null || id.isBlank()) {
            throw new ReferralException("INVALID_IDENTITY");
        }
    }
    private static void waiting(List<Finding> findings,String code,String id) {
        findings.add(new Finding(Status.WAITING,code,id));
    }
    private static void anomaly(List<Finding> findings,String code,String id) {
        findings.add(new Finding(Status.ANOMALY,code,id));
    }
}
