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
        return repository.receive(event,validator.schemaFor(event),accountScale);
    }
}
