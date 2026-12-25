package io.github.valuetodays.points.marketing.domain;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Unverified input. The authenticated source is supplied separately by the adapter. */
public record EventSubmission(String eventId, String factDomain, String factId,
                              String eventType, int schemaVersion, Instant occurredAt,
                              String subjectId, String beneficiaryId, String accountId,
                              Map<String, Object> attributes) {
    public EventSubmission {
        if (attributes != null) {
            attributes = Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
        }
    }
}
