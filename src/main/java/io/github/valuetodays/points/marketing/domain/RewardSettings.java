package io.github.valuetodays.points.marketing.domain;

import io.github.valuetodays.points.domain.SourceRef;
import io.github.valuetodays.points.domain.UsageScope;
import java.time.Duration;
import java.time.Instant;

/** Explicit reward attributes and combination policy of a campaign revision. */
public record RewardSettings(String nature, SourceRef source, UsageScope scope, Instant fixedExpiry,
                             Duration relativeValidity, String exclusiveGroup, int priority) {
    public RewardSettings {
        if (nature==null || nature.isBlank() || source==null || scope==null
                || fixedExpiry!=null && relativeValidity!=null
                || fixedExpiry!=null && !validTime(fixedExpiry)
                || relativeValidity!=null && (relativeValidity.isNegative() || relativeValidity.isZero()
                || relativeValidity.getNano()%1000!=0)) {
            throw new CampaignException("INVALID_REWARD_TERMS");
        }
        if (exclusiveGroup!=null && exclusiveGroup.isBlank()) {
            throw new CampaignException("INVALID_REWARD_CANDIDATE");
        }
    }

    private static boolean validTime(Instant at) {
        var min=Instant.ofEpochSecond(Math.floorDiv(Long.MIN_VALUE,1_000_000L),Math.floorMod(Long.MIN_VALUE,1_000_000L)*1000L);
        var max=Instant.ofEpochSecond(Math.floorDiv(Long.MAX_VALUE,1_000_000L),Math.floorMod(Long.MAX_VALUE,1_000_000L)*1000L);
        return at.getNano()%1000==0 && !at.isBefore(min) && !at.isAfter(max);
    }
}
