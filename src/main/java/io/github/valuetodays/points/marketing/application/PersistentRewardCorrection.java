package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.application.GrantService;
import io.github.valuetodays.points.application.Correction;
import io.github.valuetodays.points.application.ConsumptionAllocation;
import io.github.valuetodays.points.domain.SourceRef;
import io.github.valuetodays.points.domain.Quantity;
import java.util.List;
import io.github.valuetodays.points.marketing.domain.*;
import java.util.Map;
import java.util.Objects;

public final class PersistentRewardCorrection {
    public static final EventSchema SCHEMA=new EventSchema("reward.correction.confirmed",1,"reward-correction",
            Map.of("originalDomain",new EventSchema.Field(EventSchema.Kind.TEXT,true),
                   "originalFact",new EventSchema.Field(EventSchema.Kind.TEXT,true),
                   "campaign",new EventSchema.Field(EventSchema.Kind.TEXT,true)));
    public static final EventSchema PARTIAL_SCHEMA=new EventSchema("reward.correction.partial-authorized",1,"reward-partial-authorization",
            Map.of("originalDomain",new EventSchema.Field(EventSchema.Kind.TEXT,true),
                    "originalFact",new EventSchema.Field(EventSchema.Kind.TEXT,true),
                    "campaign",new EventSchema.Field(EventSchema.Kind.TEXT,true),
                    "units",new EventSchema.Field(EventSchema.Kind.INTEGER,true),
                    "scale",new EventSchema.Field(EventSchema.Kind.INTEGER,true),
                    "reason",new EventSchema.Field(EventSchema.Kind.TEXT,true)));
    private final BusinessEventValidator validator;
    private final RewardCorrectionRepository repository;
    private final GrantService core;

    public PersistentRewardCorrection(BusinessEventValidator validator,RewardCorrectionRepository repository,GrantService core) {
        this.validator=Objects.requireNonNull(validator);
        this.repository=Objects.requireNonNull(repository);
        this.core=Objects.requireNonNull(core);
    }

    public EventReceiptResult receive(String source,EventSubmission submission) {
        var event=validator.validate(source,submission);
        if (!SCHEMA.equals(validator.schemaFor(event))) {
            throw new EventException("INVALID_CORRECTION_EVENT");
        }
        var original=new BusinessEvent.FactIdentity(target(event,"originalDomain"),target(event,"originalFact"));
        if (original.domain().equals(SCHEMA.factDomain())) {
            throw new EventException("INVALID_CORRECTION_TARGET");
        }
        return repository.recordCorrection(event,original,target(event,"campaign"));
    }

    public RewardIntakeResult.State reconcile(BusinessEvent.FactIdentity fact,String campaignId) {
        var check=repository.fenceCorrection(fact,campaignId);
        var original=check.termination();
        if (original.state()==RewardIntakeResult.State.FAILED_FINAL
                || original.state()==RewardIntakeResult.State.BUDGET_INSUFFICIENT) {
            return original.state();
        }
        var request=PersistentRewardFulfillment.requestFor(original.plan());
        // Never submit a grant from a correction path. A positive lookup is
        // authoritative even when an old attempt marker remains; absence is not.
        var found=core.findGrant(request.caller(),request.requestId());
        if (found.isPresent()) {
            var receipt=found.orElseThrow();
            PersistentRewardFulfillment.verifyReceipt(request,original.completion(),receipt);
            repository.complete(fact,campaignId,receipt);
            return RewardIntakeResult.State.SUCCEEDED;
        }
        if (original.state()==RewardIntakeResult.State.SUCCEEDED) {
            throw new EventException("REWARD_CORE_RECEIPT_NOT_FOUND");
        }
        if (check.cancellationBlocker()!=null) {
            throw new EventException(check.cancellationBlocker());
        }
        return repository.confirmFencedUngrant(fact,campaignId);
    }

    public RewardRevocationResult revokeFull(BusinessEvent.FactIdentity fact,String campaignId) {
        if (reconcile(fact,campaignId)!=RewardIntakeResult.State.SUCCEEDED) {
            throw new EventException("REWARD_NOT_GRANTED");
        }
        var original=repository.fenceCorrection(fact,campaignId).termination();
        var request=fullRequestFor(original.plan(),original.completion());
        var prior=repository.readFullRevocation(fact,campaignId);
        var found=core.findRevocation(request.caller(),request.requestId());
        if (found.isEmpty() && prior!=null && prior.state()==RewardRevocationResult.State.REVOKED) {
            throw new EventException("REWARD_REVOCATION_RECEIPT_NOT_FOUND");
        }
        if (found.isEmpty() && responsibility(fact,campaignId).revoked().units()>0) {
            var latest=repository.readFullRevocation(fact,campaignId);
            if (latest==null || latest.state()!=RewardRevocationResult.State.REVOKED) {
                throw new EventException("PARTIAL_REVOCATION_RECORDED");
            }
            found=core.findRevocation(request.caller(),request.requestId());
            if (found.isEmpty()) {
                throw new EventException("REWARD_REVOCATION_RECEIPT_NOT_FOUND");
            }
        }
        var allocation=request.allocations().getFirst();
        Correction.RevokeReceipt receipt;
        try {
            receipt=found.orElseGet(()->core.revoke(request));
        } catch (Correction.RevocationRejected rejected) {
            // The atomic core operation, not a racing preliminary balance query,
            // decides whether the entire original batch can be reclaimed.
            if (rejected.shortfalls().size()!=1) {
                throw new EventException("REWARD_REVOCATION_MISMATCH");
            }
            var shortage=rejected.shortfalls().getFirst();
            if (!allocation.batchId().equals(shortage.batchId()) || !allocation.quantity().equals(shortage.requested())
                    || !allocation.batchId().equals(shortage.current().batchId())) {
                throw new EventException("REWARD_REVOCATION_MISMATCH");
            }
            return repository.recordFullRevocation(fact,campaignId,
                    new RewardRevocationResult(allocation.quantity(),null,shortage));
        }
        verifyRevocation(request,receipt);
        return repository.recordFullRevocation(fact,campaignId,
                new RewardRevocationResult(allocation.quantity(),receipt.id(),null));
    }

    private static void verifyRevocation(Correction.Revoke request,Correction.RevokeReceipt receipt) {
        var allocation=request.allocations().getFirst();
        if (!request.equals(receipt.request()) || receipt.effects().size()!=1) {
            throw new EventException("REWARD_REVOCATION_MISMATCH");
        }
        var effect=receipt.effects().getFirst();
        if (!allocation.batchId().equals(effect.batchId()) || !allocation.quantity().equals(effect.quantity())
                || (effect.flow()!=Correction.Flow.PENDING_REVOKED && effect.flow()!=Correction.Flow.AVAILABLE_REVOKED)) {
            throw new EventException("REWARD_REVOCATION_MISMATCH");
        }
    }

    public static Correction.Revoke fullRequestFor(RewardPlanner.Plan plan,RewardFulfillmentRepository.Completion completion) {
        var original=PersistentRewardFulfillment.requestFor(plan);
        return new Correction.Revoke(original.caller(),"revoke-full:v1:"+original.requestId(),original.accountId(),
                completion.grantId(),List.of(new ConsumptionAllocation(completion.batchId(),plan.item().quantity())),
                new SourceRef("marketing","reward-correction",completion.grantId()));
    }

    public EventReceiptResult receivePartialAuthorization(String source,EventSubmission submission) {
        var event=validator.validate(source,submission);
        if (!PARTIAL_SCHEMA.equals(validator.schemaFor(event))) {
            throw new EventException("INVALID_PARTIAL_AUTHORIZATION");
        }
        var original=new BusinessEvent.FactIdentity(target(event,"originalDomain"),target(event,"originalFact"));
        long units=(Long)event.attributes().get("units");
        long scale=(Long)event.attributes().get("scale");
        if (units<=0 || scale<0 || scale>18) {
            throw new EventException("INVALID_PARTIAL_QUANTITY");
        }
        target(event,"reason");
        return repository.recordPartialAuthorization(event,original,target(event,"campaign"),new Quantity(units,(int)scale));
    }

    public Correction.RevokeReceipt revokePartial(BusinessEvent.FactIdentity authorization) {
        var approved=repository.partialAuthorization(authorization);
        if (reconcile(approved.original(),approved.campaignId())!=RewardIntakeResult.State.SUCCEEDED) {
            throw new EventException("REWARD_NOT_GRANTED");
        }
        var original=repository.fenceCorrection(approved.original(),approved.campaignId()).termination();
        var request=partialRequestFor(approved,original.plan(),original.completion());
        var found=core.findRevocation(request.caller(),request.requestId());
        if (found.isEmpty() && approved.receiptId()!=null) {
            throw new EventException("REWARD_REVOCATION_RECEIPT_NOT_FOUND");
        }
        // A rejected exact amount remains unexecuted; there is no reduced substitute.
        var receipt=found.orElseGet(()->core.revoke(request));
        verifyRevocation(request,receipt);
        repository.recordPartialSuccess(authorization,receipt.id());
        return receipt;
    }

    public RewardCorrectionRepository.Responsibility responsibility(BusinessEvent.FactIdentity fact,String campaignId) {
        return repository.responsibility(fact,campaignId);
    }

    public static Correction.Revoke partialRequestFor(RewardCorrectionRepository.PartialAuthorization approved,
                                                        RewardPlanner.Plan plan,RewardFulfillmentRepository.Completion completion) {
        var original=PersistentRewardFulfillment.requestFor(plan);
        var id=approved.authorization();
        var key="revoke-partial:v1:"+id.domain().length()+":"+id.domain()+id.factId().length()+":"+id.factId();
        return new Correction.Revoke(original.caller(),key,original.accountId(),completion.grantId(),
                List.of(new ConsumptionAllocation(completion.batchId(),approved.quantity())),
                new SourceRef("marketing","reward-partial-authorization",id.factId()));
    }

    private static String target(BusinessEvent event,String name) {
        if (!(event.attributes().get(name) instanceof String value) || value.isBlank()) {
            throw new EventException("INVALID_CORRECTION_TARGET");
        }
        return value;
    }
}
