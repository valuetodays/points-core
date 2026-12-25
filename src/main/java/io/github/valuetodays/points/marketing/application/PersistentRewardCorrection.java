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
        throw new EventException("CORRECTION_NOT_IMPLEMENTED");
    }

    public RewardIntakeResult.State reconcile(BusinessEvent.FactIdentity fact,String campaignId) {
        throw new EventException("CORRECTION_NOT_IMPLEMENTED");
    }
}
