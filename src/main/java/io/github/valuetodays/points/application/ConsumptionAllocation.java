package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.Quantity;

public record ConsumptionAllocation(String batchId, Quantity quantity) {}
