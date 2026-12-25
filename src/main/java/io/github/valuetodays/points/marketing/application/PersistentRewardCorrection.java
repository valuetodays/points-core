package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.application.GrantService;
import io.github.valuetodays.points.marketing.domain.*;
import java.util.Map;
import java.util.Objects;

public final class PersistentRewardCorrection {
    public static final EventSchema SCHEMA=new EventSchema("reward.correction.confirmed",1,"reward-correction",
            Map.of("originalDomain",new EventSchema.Field(EventSchema.Kind.TEXT,true),
                   "originalFact",new EventSchema.Field(EventSchema.Kind.TEXT,true),
                   "campaign",new EventSchema.Field(EventSchema.Kind.TEXT,true)));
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
        throw new EventException("REVOCATION_NOT_IMPLEMENTED");
    }

    private static String target(BusinessEvent event,String name) {
        if (!(event.attributes().get(name) instanceof String value) || value.isBlank()) {
            throw new EventException("INVALID_CORRECTION_TARGET");
        }
        return value;
    }
}
