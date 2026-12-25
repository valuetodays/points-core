package io.github.valuetodays.points.marketing.domain;

/** Frozen qualification only, not an award plan, reservation or grant. */
public record QualificationDecision(String campaignId, long campaignVersion, Long eventRevision,
                                    Campaign.Status eventStatus, Campaign.Status receiptStatus,
                                    Outcome outcome, String reason) {
    public enum Outcome {
        QUALIFIED, NO_PUBLISHED_REVISION, EVENT_NOT_ACTIVE, EVENT_TYPE_MISMATCH,
        RECEIPT_NOT_ACTIVE, CONDITION_NOT_MATCHED, CONDITION_REJECTED
    }
}
