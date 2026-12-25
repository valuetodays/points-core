package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.DomainException;
import java.util.List;

public record GrantRequest(String caller, String requestId, String accountId, List<GrantItem> items) {
    public GrantRequest {
        if (caller == null || caller.isBlank() || requestId == null || requestId.isBlank()
                || accountId == null || accountId.isBlank() || items == null || items.isEmpty()
                || items.stream().anyMatch(java.util.Objects::isNull)) {
            throw new DomainException("INVALID_GRANT_REQUEST");
        }
        items = List.copyOf(items);
    }
}
