package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.Quantity;
import java.time.Instant;

public record ExpiredBatch(String batchId, Quantity quantity, Instant expiresAt) {}
