package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.*;

public record GrantItem(String nature, SourceRef source, Quantity quantity) {
    public GrantItem {
        if (nature == null || nature.isBlank() || source == null || quantity == null) {
            throw new DomainException("INVALID_GRANT_ITEM");
        }
        if (quantity.units() == 0) {
            throw new DomainException("NON_POSITIVE_ASSET");
        }
    }
}
