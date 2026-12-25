package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.application.GrantItem;
import io.github.valuetodays.points.domain.SourceRef;
import io.github.valuetodays.points.domain.UsageScope;
import io.github.valuetodays.points.marketing.domain.RewardCalculation;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/** Reward attributes and validity intent; no actual grant. */
public record RewardTerms(String nature,SourceRef source,UsageScope scope,Instant fixedExpiry,Duration relativeValidity) {
    public Optional<GrantItem> materialize(RewardCalculation reward,Instant occurredAt,Instant firstReceivedAt) {
        throw new UnsupportedOperationException("RED: reward terms and expiry");
    }
}
