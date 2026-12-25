package io.github.valuetodays.points.marketing.domain;

/** Frozen qualification only, not an award plan, reservation or grant. */
public record QualificationDecision(String campaignId, long campaignVersion, Long eventRevision,
                                    Campaign.Status eventStatus, Campaign.Status receiptStatus,
                                    Outcome outcome, String reason) {
    public QualificationDecision {
        if (campaignId == null || campaignId.isBlank() || campaignVersion < 0
                || eventStatus == null || receiptStatus == null || outcome == null
                || (eventRevision == null) != (outcome == Outcome.NO_PUBLISHED_REVISION)
                || (eventRevision != null && (eventRevision <= 0 || eventRevision > campaignVersion))
                || (reason != null) != (outcome == Outcome.CONDITION_REJECTED)
                || (reason != null && !reason.equals("CONDITION_SCHEMA_MISMATCH") && !reason.equals("MISSING_CONDITION_ATTRIBUTE"))) {
            throw new IllegalArgumentException("Invalid qualification decision");
        }
    }

    public enum Outcome {
        QUALIFIED, NO_PUBLISHED_REVISION, EVENT_NOT_ACTIVE, EVENT_TYPE_MISMATCH,
        RECEIPT_NOT_ACTIVE, CONDITION_NOT_MATCHED, CONDITION_REJECTED
    }
}
