package io.github.valuetodays.points.marketing.domain;

import io.github.valuetodays.points.domain.SourceRef;
import io.github.valuetodays.points.domain.UsageScope;
import java.time.Duration;
import java.time.Instant;

/** Explicit reward attributes and combination policy of a campaign revision. */
public record RewardSettings(String nature, SourceRef source, UsageScope scope, Instant fixedExpiry,
                             Duration relativeValidity, String exclusiveGroup, int priority) {}
