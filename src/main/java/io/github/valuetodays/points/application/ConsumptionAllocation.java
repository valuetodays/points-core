package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.DomainException;
import io.github.valuetodays.points.domain.Quantity;

public record ConsumptionAllocation(String batchId, Quantity quantity) {
    public ConsumptionAllocation {
        if (batchId == null || batchId.isBlank() || quantity == null || quantity.units() <= 0) {
            throw new DomainException("INVALID_ALLOCATION");
        }
    }
}
