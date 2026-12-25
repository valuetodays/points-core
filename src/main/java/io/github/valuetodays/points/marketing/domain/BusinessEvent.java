package io.github.valuetodays.points.marketing.domain;

import java.time.Instant;
import java.util.Map;

/** Validated immutable fact snapshot; not a persisted acceptance or reward decision. */
public record BusinessEvent(MessageIdentity message, FactIdentity fact, String eventType,
                            int schemaVersion, Instant occurredAt, Instant validatedAt,
                            String subjectId, String beneficiaryId, String accountId,
                            Map<String, Object> attributes) {
    public record MessageIdentity(String source, String eventId) {}
    public record FactIdentity(String domain, String factId) {}

    public BusinessEvent {
        attributes = Map.copyOf(attributes);
    }
}
