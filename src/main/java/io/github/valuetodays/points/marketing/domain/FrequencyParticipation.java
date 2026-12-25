package io.github.valuetodays.points.marketing.domain;

import java.time.Instant;

/** A trusted historical occupation/fulfillment fact, not an account or campaign revision. */
public record FrequencyParticipation(String campaignId, String beneficiaryId, BusinessEvent.FactIdentity fact,
                                     Instant occurredAt, State state) {
    /**
     * FAILED_FINAL represents confirmed no delivery AND no possible future submission.
     * A reversal of a successful reward does not change its frequency state.
     */
    public enum State { PENDING, UNKNOWN, SUCCEEDED, FAILED_FINAL }

    public FrequencyParticipation {
        if (blank(campaignId) || blank(beneficiaryId) || !validFact(fact) || state == null) {
            throw new EventException("INVALID_FREQUENCY_ENTRY");
        }
        FrequencyPolicy.requireEventTime(occurredAt);
    }

    static boolean validFact(BusinessEvent.FactIdentity fact) {
        return fact != null && !blank(fact.domain()) && !blank(fact.factId());
    }

    static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
