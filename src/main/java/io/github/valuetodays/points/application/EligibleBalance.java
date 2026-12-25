package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.Quantity;
import java.time.Instant;

public record EligibleBalance(String accountId, String purpose, Instant observedAt, Quantity available, Quantity eligible) {}
