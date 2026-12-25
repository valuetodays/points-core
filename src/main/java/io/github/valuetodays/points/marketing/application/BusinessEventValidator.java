package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.BusinessEvent;
import io.github.valuetodays.points.marketing.domain.EventSchema;
import io.github.valuetodays.points.marketing.domain.EventSubmission;
import java.time.Clock;
import java.util.Collection;

public final class BusinessEventValidator {
    public BusinessEventValidator(EventSourceAuthorization authorization, Clock clock, Collection<EventSchema> schemas) {}

    public BusinessEvent validate(String authenticatedSource, EventSubmission submission) {
        throw new UnsupportedOperationException("MKT-02A1 not implemented");
    }
}
