package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.Quantity;
import java.time.Instant;
import java.util.List;

public record ConsumptionReceipt(String id, ConsumptionRequest request, Instant occurredAt, String policyVersion,
                                 Quantity balanceAfter, Quantity eligibleAfter, List<ConsumptionAllocation> allocations) {
    public ConsumptionReceipt {
        allocations = List.copyOf(allocations);
    }
}
