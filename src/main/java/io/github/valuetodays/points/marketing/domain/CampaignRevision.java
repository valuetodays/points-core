package io.github.valuetodays.points.marketing.domain;

import java.time.Instant;

public record CampaignRevision(long number, CampaignConfig config, Instant publishedAt,
                               String operator, String reason) {}
