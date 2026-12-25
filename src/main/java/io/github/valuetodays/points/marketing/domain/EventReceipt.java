package io.github.valuetodays.points.marketing.domain;

import java.time.Instant;

/** Original persisted fact, not a campaign qualification or reward decision. */
public record EventReceipt(BusinessEvent event, Instant receivedAt) {}
