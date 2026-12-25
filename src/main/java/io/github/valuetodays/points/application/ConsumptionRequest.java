package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.*;

public record ConsumptionRequest(String caller, String requestId, String accountId, Quantity quantity,
                                 String purpose, SourceRef source) {
    public ConsumptionRequest {
        if (caller == null || caller.isBlank() || requestId == null || requestId.isBlank()
                || accountId == null || accountId.isBlank() || quantity == null || source == null) {
            throw new DomainException("INVALID_CONSUMPTION_REQUEST");
        }
        if (quantity.units() == 0) {
            throw new DomainException("NON_POSITIVE_CONSUMPTION");
        }
        UsageScope.validatePurpose(purpose);
    }
}
