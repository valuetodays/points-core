package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.Quantity;
import io.github.valuetodays.points.domain.DomainException;
import java.util.HashSet;
import java.time.Instant;
import java.util.List;

public record ConsumptionReceipt(String id, ConsumptionRequest request, Instant occurredAt, String policyVersion,
                                 Quantity balanceAfter, Quantity eligibleAfter, List<ConsumptionAllocation> allocations) {
    public ConsumptionReceipt {
        allocations = List.copyOf(allocations);
        var total = new Quantity(0, request.quantity().scale());
        var seen = new HashSet<String>();
        for (var a : allocations) {
            if (!seen.add(a.batchId())) {
                throw new DomainException("INVALID_ALLOCATION");
            }
            total = total.add(a.quantity());
        }
        if (!total.equals(request.quantity()) || eligibleAfter.scale() != request.quantity().scale()
                || balanceAfter.scale() != request.quantity().scale() || eligibleAfter.units() > balanceAfter.units()) {
            throw new DomainException("INVALID_ALLOCATION");
        }
    }
}
