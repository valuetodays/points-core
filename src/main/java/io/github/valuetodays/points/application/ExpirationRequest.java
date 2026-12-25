package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.DomainException;

public record ExpirationRequest(String caller, String requestId, String accountId) {
    public ExpirationRequest {
        if (caller == null || caller.isBlank() || requestId == null || requestId.isBlank()
                || accountId == null || accountId.isBlank()) {
            throw new DomainException("INVALID_EXPIRATION_REQUEST");
        }
    }
}
