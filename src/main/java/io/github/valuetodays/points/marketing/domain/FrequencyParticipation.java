package io.github.valuetodays.points.marketing.domain;

import java.time.Instant;

/** A trusted historical occupation/fulfillment fact, not an account or campaign revision. */
public record FrequencyParticipation(String campaignId, String beneficiaryId, BusinessEvent.FactIdentity fact,
                                     Instant occurredAt, State state) {
    public enum State { PENDING, UNKNOWN, SUCCEEDED, FAILED_FINAL }
}
