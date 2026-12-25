package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.application.GrantReceipt;
import io.github.valuetodays.points.application.GrantRequest;
import io.github.valuetodays.points.application.GrantService;
import io.github.valuetodays.points.marketing.domain.BusinessEvent;
import io.github.valuetodays.points.marketing.domain.EventException;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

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
        return withAttempt(fact,campaignId,work,()->{
            var receipt=core.grant(request);
            repository.complete(fact,campaignId,receipt);
            return receipt;
        });
    }

    public GrantReceipt recover(BusinessEvent.FactIdentity fact,String campaignId) {
        var work=repository.resume(fact,campaignId);
        var request=requestFor(work.plan());
        return withAttempt(fact,campaignId,work,()->{
            var found=core.findGrant(request.caller(),request.requestId());
            if (work.completion()!=null && found.isEmpty()) {
                throw new EventException("REWARD_CORE_RECEIPT_NOT_FOUND");
            }
            // A missing lookup is not proof of failure: replay only the immutable request.
            var original=found.orElseGet(()->core.grant(request));
            verifyReceipt(request,work.completion(),original);
            repository.complete(fact,campaignId,original);
            return original;
        });
    }

    public RewardIntakeResult.State terminateExpired(BusinessEvent.FactIdentity fact,String campaignId) {
        var fenced=repository.fenceExpired(fact,campaignId);
        if (fenced.state()==RewardIntakeResult.State.FAILED_FINAL) {
            return fenced.state();
        }
        var request=requestFor(fenced.plan());
        // The fence was committed with no possible tracked in-flight submission.
        // No new grant is issued here, including on an empty lookup.
        var found=core.findGrant(request.caller(),request.requestId());
        if (found.isPresent()) {
            var original=found.orElseThrow();
            verifyReceipt(request,fenced.completion(),original);
            repository.complete(fact,campaignId,original);
            return RewardIntakeResult.State.SUCCEEDED;
        }
        if (fenced.state()==RewardIntakeResult.State.SUCCEEDED) {
            throw new EventException("REWARD_CORE_RECEIPT_NOT_FOUND");
        }
        return repository.confirmFencedUngrant(fact,campaignId);
    }

    private static void verifyReceipt(GrantRequest request,RewardFulfillmentRepository.Completion completion,GrantReceipt original) {
        if (!request.equals(original.request()) || (completion!=null && (!completion.grantId().equals(original.id())
                || !completion.batchId().equals(original.batches().getFirst().id())))) {
            throw new EventException("REWARD_RECEIPT_MISMATCH");
        }
    }

    private GrantReceipt withAttempt(BusinessEvent.FactIdentity fact,String campaignId,RewardFulfillmentRepository.Work work,
                                     Supplier<GrantReceipt> action) {
        GrantReceipt result;
        try {
            result=action.get();
        } catch (RuntimeException | Error ex) {
            // Synchronous core call has returned/thrown; no background submit continues.
            // If marker removal fails, retain it conservatively; never clear it on a timer.
            try {
                finish(fact,campaignId,work);
            } catch (RuntimeException cleanup) {
                ex.addSuppressed(cleanup);
            }
            throw ex;
        }
        finish(fact,campaignId,work);
        return result;
    }

    private void finish(BusinessEvent.FactIdentity fact,String campaignId,RewardFulfillmentRepository.Work work) {
        if (work.attemptId()!=null) {
            repository.endAttempt(fact,campaignId,work.attemptId());
        }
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
