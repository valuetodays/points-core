package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.EventSubmission;
import java.util.Objects;

/** Trusted adapter provides authenticated source and the target account's scale. */
public final class PersistentRewardIntake {
    private final BusinessEventValidator validator;
    private final RewardIntakeRepository repository;

    public PersistentRewardIntake(BusinessEventValidator validator,RewardIntakeRepository repository) {
        this.validator=Objects.requireNonNull(validator);
        this.repository=Objects.requireNonNull(repository);
    }

    public RewardIntakeResult receive(String source,EventSubmission submission,int accountScale) {
        var event=validator.validate(source,submission);
        if (PersistentRewardCorrection.SCHEMA.eventType().equals(event.eventType())
                || PersistentRewardCorrection.SCHEMA.factDomain().equals(event.fact().domain())
                || PersistentRewardCorrection.PARTIAL_SCHEMA.eventType().equals(event.eventType())
                || PersistentRewardCorrection.PARTIAL_SCHEMA.factDomain().equals(event.fact().domain())) {
            throw new io.github.valuetodays.points.marketing.domain.EventException("INVALID_REWARD_EVENT");
        }
        return repository.receive(event,validator.schemaFor(event),accountScale);
    }
}
