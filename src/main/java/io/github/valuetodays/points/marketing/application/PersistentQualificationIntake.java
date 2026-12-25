package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.*;
import java.util.Objects;

/** The trusted adapter must authenticate the source before invoking this entry point. */
public final class PersistentQualificationIntake {
    private final BusinessEventValidator validator;
    private final QualificationRepository repository;

    public PersistentQualificationIntake(BusinessEventValidator validator, QualificationRepository repository) {
        this.validator = Objects.requireNonNull(validator);
        this.repository = Objects.requireNonNull(repository);
    }

    public QualificationResult receive(String authenticatedSource, EventSubmission submission) {
        var event = validator.validate(authenticatedSource, submission);
        return repository.qualify(event, validator.schemaFor(event));
    }
}
