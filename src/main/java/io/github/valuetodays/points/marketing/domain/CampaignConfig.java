package io.github.valuetodays.points.marketing.domain;

import java.time.Instant;

/** Initial fixed-reward draft shape. A draft may be incomplete; publication validates it. */
public record CampaignConfig(String eventType, Long fixedRewardUnits, int scale,
                             Instant startsAt, Instant endsAt) {}
