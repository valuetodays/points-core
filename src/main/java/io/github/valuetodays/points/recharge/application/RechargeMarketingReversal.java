package io.github.valuetodays.points.recharge.application;

import io.github.valuetodays.points.application.GrantService;
import io.github.valuetodays.points.marketing.application.*;
import io.github.valuetodays.points.marketing.domain.*;
import io.github.valuetodays.points.recharge.domain.*;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Derive existing marketing correction events only from a matched, persisted refund. */
public final class RechargeMarketingReversal {
    public enum State { NOT_GRANTED, WAIT_EXECUTION, WAIT_COORDINATION, REVOKED }
    public record Result(String campaignId,State state,RewardRevocationResult revocation,
                         RewardCorrectionRepository.Responsibility responsibility,String blocker) {}

    private static final String SOURCE="recharge-refund";
    private final RechargeRepository recharge;
    private final RewardCorrectionRepository marketing;
    private final GrantService core;
    private final Clock clock;

    public RechargeMarketingReversal(RechargeRepository recharge,RewardCorrectionRepository marketing,GrantService core,Clock clock) {
        this.recharge=Objects.requireNonNull(recharge);
        this.marketing=Objects.requireNonNull(marketing);
        this.core=Objects.requireNonNull(core);
        this.clock=Objects.requireNonNull(clock);
    }

    private record Original(RefundReceipt refund,RechargeOrder order) {}

    public List<Result> reverse(String refundId) {
        var original=recharge.read(tx->{
            var refund=RechargePurchaseReversal.matched(tx,refundId);
            var payment=tx.paymentById(refund.fact().paymentId()).orElseThrow(()->new RechargeException("PAYMENT_NOT_FOUND"));
            var order=tx.orderById(payment.fact().orderId()).orElseThrow(()->new RechargeException("ORDER_NOT_FOUND"));
            return new Original(refund,order);
        });
        var fact=new BusinessEvent.FactIdentity(RechargeMarketingBridge.SCHEMA.factDomain(),original.refund().fact().paymentId());
        var campaigns=marketing.fenceAndListCampaigns(fact);
        var results=new ArrayList<Result>();
        for (var campaign:campaigns) {
            var submission=submission(original,fact,campaign);
            // Only this exact, server-derived event is authorized. The existing
            // marketing protocol validates and persists it independently.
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
                    // Never manufacture or execute an authorization for the remainder.
                    results.add(new Result(campaign,State.WAIT_COORDINATION,null,correction.responsibility(fact,campaign),ex.code()));
                } else {
                    throw ex;
                }
            }
        }
        return List.copyOf(results);
    }

    private static EventSubmission submission(Original original,BusinessEvent.FactIdentity fact,String campaign) {
        var refund=original.refund().fact();
        var schema=PersistentRewardCorrection.SCHEMA;
        var id="refund:v1:"+part(refund.refundId())+part(campaign);
        return new EventSubmission(id,schema.factDomain(),id,schema.eventType(),schema.version(),
                refund.occurredAt(),original.order().id(),RechargeMarketingBridge.beneficiaryKey(original.order().beneficiary()),
                original.order().accountId(),Map.of("originalDomain",fact.domain(),"originalFact",fact.factId(),"campaign",campaign));
    }

    private static String part(String value) {
        return value.length()+":"+value;
    }
}
