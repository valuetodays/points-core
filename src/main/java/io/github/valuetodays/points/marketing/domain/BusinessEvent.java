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

    /** Transport identity and verification time do not change canonical business content. */
    public boolean sameFact(BusinessEvent other) {
        return fact.equals(other.fact) && eventType.equals(other.eventType)
                && schemaVersion == other.schemaVersion && occurredAt.equals(other.occurredAt)
                && subjectId.equals(other.subjectId) && beneficiaryId.equals(other.beneficiaryId)
                && accountId.equals(other.accountId) && attributes.equals(other.attributes);
    }

    public BusinessEvent {
        attributes = Map.copyOf(attributes);
    }
}
