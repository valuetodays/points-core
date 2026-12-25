package io.github.valuetodays.points.marketing.domain;

import java.time.Instant;

/** Successful operations in aggregate version order; not an authorization decision. */
public record CampaignOperation(Type type, long version, long revision, Instant at,
                                String operator, String reason) {
    public enum Type { SAVE_DRAFT, PUBLISH, PAUSE, RESUME, END }
}
