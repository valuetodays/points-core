package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.application.GrantReceipt;
import io.github.valuetodays.points.application.GrantRequest;
import io.github.valuetodays.points.application.GrantService;
import io.github.valuetodays.points.marketing.domain.BusinessEvent;
import io.github.valuetodays.points.marketing.domain.EventException;
import java.util.List;
import java.util.Objects;

/** Execute only a persisted reward; never accept a caller-composed grant request. */
public final class PersistentRewardFulfillment {
    private final RewardFulfillmentRepository repository;
    private final GrantService core;

    public PersistentRewardFulfillment(RewardFulfillmentRepository repository,GrantService core) {
        this.repository=Objects.requireNonNull(repository);
        this.core=Objects.requireNonNull(core);
    }

    public GrantReceipt fulfill(BusinessEvent.FactIdentity fact,String campaignId) {
        var work=repository.begin(fact,campaignId);
        var request=requestFor(work.plan());
        if (work.completion()!=null) {
            var original=core.findGrant(request.caller(),request.requestId())
                    .orElseThrow(()->new EventException("REWARD_CORE_RECEIPT_NOT_FOUND"));
            if (!request.equals(original.request()) || !work.completion().grantId().equals(original.id())
                    || !work.completion().batchId().equals(original.batches().getFirst().id())) {
                throw new EventException("REWARD_RECEIPT_MISMATCH");
            }
            return original;
        }
        // begin committed UNKNOWN before the independent core transaction; any error
        // leaves that occupation intact for later recovery, never a blind release.
        var receipt=core.grant(request);
        repository.complete(fact,campaignId,receipt);
        return receipt;
    }

    public GrantReceipt recover(BusinessEvent.FactIdentity fact,String campaignId) {
        var work=repository.resume(fact,campaignId);
        var request=requestFor(work.plan());
        var found=core.findGrant(request.caller(),request.requestId());
        if (work.completion()!=null && found.isEmpty()) {
            throw new EventException("REWARD_CORE_RECEIPT_NOT_FOUND");
        }
        // A missing lookup is not proof of failure: only replay the same immutable
        // request against core's transactional idempotency boundary.
        var original=found.orElseGet(()->core.grant(request));
        if (!request.equals(original.request())) {
            throw new EventException("REWARD_RECEIPT_MISMATCH");
        }
        if (work.completion()!=null && (!work.completion().grantId().equals(original.id())
                || !work.completion().batchId().equals(original.batches().getFirst().id()))) {
            throw new EventException("REWARD_RECEIPT_MISMATCH");
        }
        repository.complete(fact,campaignId,original);
        return original;
    }

    public RewardIntakeResult.State terminateExpired(BusinessEvent.FactIdentity fact,String campaignId) {
        throw new UnsupportedOperationException("MKT-05B2 not implemented");
    }

    public static GrantRequest requestFor(RewardPlanner.Plan plan) {
        // Length-prefixed UTF-16 components avoid delimiter collisions. The v1 prefix
        // identifies the single-reward-item contract; never vary with revision or attempt.
        var key="reward:v1:"+part(plan.campaignId())+part(plan.fact().domain())+part(plan.fact().factId())+part(plan.beneficiaryId());
        return new GrantRequest("marketing-reward",key,plan.accountId(),List.of(plan.item()));
    }

    private static String part(String value) {
        return value.length()+":"+value;
    }
}
