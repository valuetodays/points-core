package io.github.valuetodays.points.marketing.domain;

import java.util.Optional;

/** Preview of time/type eligibility, not a frozen qualification or reward. */
public record CampaignMatch(String campaignId, Outcome outcome, Optional<CampaignRevision> eventRevision,
                            Campaign.Status eventStatus, Campaign.Status receiptStatus) {
    public enum Outcome { MATCHED, NO_PUBLISHED_REVISION, EVENT_NOT_ACTIVE, EVENT_TYPE_MISMATCH, RECEIPT_NOT_ACTIVE }
}
