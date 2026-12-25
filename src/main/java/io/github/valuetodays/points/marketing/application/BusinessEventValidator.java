package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.BusinessEvent;
import io.github.valuetodays.points.marketing.domain.EventException;
import io.github.valuetodays.points.marketing.domain.EventSchema;
import io.github.valuetodays.points.marketing.domain.EventSubmission;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** Stateless validation; durable receipt, deduplication and campaign matching are separate stages. */
public final class BusinessEventValidator {
    private record SchemaKey(String type, int version) {}

    private final EventSourceAuthorization authorization;
    private final Clock clock;
    private final Map<SchemaKey, EventSchema> schemas;

    public BusinessEventValidator(EventSourceAuthorization authorization, Clock clock, Collection<EventSchema> schemas) {
        this.authorization = Objects.requireNonNull(authorization);
        this.clock = Objects.requireNonNull(clock);
        var indexed = new HashMap<SchemaKey, EventSchema>();
        for (var schema : schemas) {
            if (schema == null || blank(schema.eventType()) || blank(schema.factDomain()) || schema.version() <= 0) {
                throw new EventException("INVALID_EVENT_SCHEMA");
            }
            for (var field : schema.fields().entrySet()) {
                if (blank(field.getKey()) || field.getValue().kind() == null) {
                    throw new EventException("INVALID_EVENT_SCHEMA");
                }
            }
            if (indexed.putIfAbsent(new SchemaKey(schema.eventType(), schema.version()), schema) != null) {
                throw new EventException("DUPLICATE_EVENT_SCHEMA");
            }
        }
        this.schemas = Map.copyOf(indexed);
    }

    public BusinessEvent validate(String authenticatedSource, EventSubmission submission) {
        if (blank(authenticatedSource)) {
            throw new EventException("UNTRUSTED_EVENT");
        }
        if (submission == null || blank(submission.eventId()) || blank(submission.factDomain())
                || blank(submission.factId()) || blank(submission.eventType()) || blank(submission.subjectId())
                || blank(submission.beneficiaryId()) || blank(submission.accountId())) {
            throw new EventException("INVALID_EVENT_IDENTITY");
        }
        if (!authorization.allowed(authenticatedSource, submission)) {
            throw new EventException("UNTRUSTED_EVENT");
        }

        var schema = schemas.get(new SchemaKey(submission.eventType(), submission.schemaVersion()));
        if (schema == null) {
            throw new EventException("UNKNOWN_EVENT_SCHEMA");
        }
        if (!schema.factDomain().equals(submission.factDomain())) {
            throw new EventException("INVALID_FACT_DOMAIN");
        }

        Instant occurredAt = submission.occurredAt();
        if (occurredAt == null || occurredAt.getNano() % 1000 != 0) {
            throw new EventException("INVALID_EVENT_TIME");
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (occurredAt.isAfter(now)) {
            throw new EventException("FUTURE_EVENT");
        }
        validateAttributes(schema, submission.attributes());
        return new BusinessEvent(new BusinessEvent.MessageIdentity(authenticatedSource, submission.eventId()),
                new BusinessEvent.FactIdentity(submission.factDomain(), submission.factId()),
                submission.eventType(), submission.schemaVersion(), occurredAt, now, submission.subjectId(),
                submission.beneficiaryId(), submission.accountId(), submission.attributes());
    }

    EventSchema schemaFor(BusinessEvent event) {
        var schema = schemas.get(new SchemaKey(event.eventType(), event.schemaVersion()));
        if (schema == null) {
            throw new EventException("UNKNOWN_EVENT_SCHEMA");
        }
        return schema;
    }

    private static void validateAttributes(EventSchema schema, Map<String, Object> attributes) {
        if (attributes == null) {
            throw new EventException("INVALID_EVENT_ATTRIBUTE");
        }
        for (String name : attributes.keySet()) {
            if (name == null || !schema.fields().containsKey(name)) {
                throw new EventException("UNKNOWN_EVENT_ATTRIBUTE");
            }
        }
        for (var entry : schema.fields().entrySet()) {
            if (entry.getValue().required() && !attributes.containsKey(entry.getKey())) {
                throw new EventException("MISSING_EVENT_ATTRIBUTE");
            }
        }
        for (var entry : attributes.entrySet()) {
            Object value = entry.getValue();
            boolean valid = switch (schema.fields().get(entry.getKey()).kind()) {
                case TEXT -> value instanceof String;
                case BOOLEAN -> value instanceof Boolean;
                case INTEGER -> value instanceof Long;
            };
            if (!valid) {
                throw new EventException("INVALID_EVENT_ATTRIBUTE");
            }
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
