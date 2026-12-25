package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.EventReceiptResult;
import io.github.valuetodays.points.marketing.domain.EventSubmission;
import java.util.Objects;

/** Trusted adapter entry point; validation precedes any receipt or replay lookup. */
public final class PersistentEventIntake {
    private final BusinessEventValidator validator;
    private final EventReceiptRepository repository;

    public PersistentEventIntake(BusinessEventValidator validator, EventReceiptRepository repository) {
        this.validator = Objects.requireNonNull(validator);
        this.repository = Objects.requireNonNull(repository);
    }

    public EventReceiptResult receive(String authenticatedSource, EventSubmission submission) {
        return repository.receive(validator.validate(authenticatedSource, submission));
    }
}
