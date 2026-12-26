package io.github.valuetodays.points.referral.application;

import io.github.valuetodays.points.application.GrantService;
import io.github.valuetodays.points.marketing.application.*;
import io.github.valuetodays.points.marketing.domain.*;
import io.github.valuetodays.points.recharge.application.RechargeRepository;
import io.github.valuetodays.points.recharge.domain.*;
import io.github.valuetodays.points.referral.domain.ReferralException;
import io.github.valuetodays.points.referral.domain.RegistrationQualification.Role;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Correct one original first-payment role; trusted internal composition, not a client endpoint. */
public final class ReferralRefundReversal {
    public enum State { NOT_GRANTED, WAIT_EXECUTION, WAIT_COORDINATION, REVOKED }
    public record Result(String campaignId,State state,RewardRevocationResult revocation,
                         RewardCorrectionRepository.Responsibility responsibility,String blocker) {}
    private static final String SOURCE="referral-refund";
    private final RechargeRepository recharge;
    private final RewardCorrectionRepository marketing;
    private final GrantService core;
    private final Clock clock;

    public ReferralRefundReversal(RechargeRepository recharge,RewardCorrectionRepository marketing,GrantService core,Clock clock) {
        this.recharge=Objects.requireNonNull(recharge);
        this.marketing=Objects.requireNonNull(marketing);
        this.core=Objects.requireNonNull(core);
        this.clock=Objects.requireNonNull(clock);
    }

    public List<Result> reverse(String refundId,Role role) {
        Objects.requireNonNull(role);
        var refund=recharge.read(tx->{
            var receipt=tx.refundById(refundId).orElseThrow(()->new RechargeException("REFUND_NOT_FOUND"));
            if (receipt.outcome()!=RefundReceipt.Outcome.MATCHED || !tx.hasMatchedRefund(receipt.fact().paymentId())) {
                throw new RechargeException("REFUND_NOT_MATCHED");
            }
            if (!tx.refundFenceAcknowledged(refundId)) {
                throw new ReferralException("REFERRAL_REFUND_FENCE_INCOMPLETE");
            }
            return receipt;
        });
        var paymentId=refund.fact().paymentId();
        if (!new ReferralRefundFence(marketing).status(paymentId).complete()) {
            throw new ReferralException("REFERRAL_REFUND_FENCE_INCOMPLETE");
        }
        var fact=ReferralRefundFence.facts(paymentId).get(role==Role.INVITER?1:2);
        var observed=marketing.auditFact(fact);
        // An absent selection is not a core receipt observation. A delayed, previously
        // authorized intake can still persist a terminal fenced selection; replay sees it.
        var results=new ArrayList<Result>();
        for (var campaign:observed.campaigns()) {
            var original=Objects.requireNonNull(observed.original());
            var submission=submission(refund,original,campaign);
            var validator=new BusinessEventValidator((source,event)->SOURCE.equals(source) && submission.equals(event),
                    clock,List.of(PersistentRewardCorrection.SCHEMA));
            var correction=new PersistentRewardCorrection(validator,marketing,core);
            correction.receive(SOURCE,submission);
            try {
                var state=correction.reconcile(fact,campaign);
                if (state==RewardIntakeResult.State.FAILED_FINAL || state==RewardIntakeResult.State.BUDGET_INSUFFICIENT) {
                    results.add(new Result(campaign,State.NOT_GRANTED,null,null,null));
                    continue;
                }
                if (state!=RewardIntakeResult.State.SUCCEEDED) {
                    throw new EventException("REWARD_OUTCOME_CONFLICT");
                }
                var result=correction.revokeFull(fact,campaign);
                results.add(new Result(campaign,result.state()==RewardRevocationResult.State.REVOKED
                        ?State.REVOKED:State.WAIT_COORDINATION,result,correction.responsibility(fact,campaign),null));
            } catch (EventException ex) {
                if ("REWARD_EXECUTION_IN_PROGRESS".equals(ex.code()) || "REWARD_TERMINATION_UNPROVEN".equals(ex.code())) {
                    results.add(new Result(campaign,State.WAIT_EXECUTION,null,null,ex.code()));
                } else if ("PARTIAL_REVOCATION_RECORDED".equals(ex.code())) {
                    results.add(new Result(campaign,State.WAIT_COORDINATION,null,correction.responsibility(fact,campaign),ex.code()));
                } else {
                    throw ex;
                }
            }
        }
        return List.copyOf(results);
    }

    private static EventSubmission submission(RefundReceipt receipt,BusinessEvent original,String campaign) {
        var refund=receipt.fact();
        var schema=PersistentRewardCorrection.SCHEMA;
        var fact=original.fact();
        var id="referral-refund:v1:"+part(refund.refundId())+part(fact.domain())+part(fact.factId())+part(campaign);
        return new EventSubmission(id,schema.factDomain(),id,schema.eventType(),schema.version(),
                refund.occurredAt(),original.subjectId(),original.beneficiaryId(),original.accountId(),
                Map.of("originalDomain",fact.domain(),"originalFact",fact.factId(),"campaign",campaign));
    }

    private static String part(String value) {
        return value.length()+":"+value;
    }
}
