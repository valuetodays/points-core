package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.*;

public record GrantItem(String nature, SourceRef source, Quantity quantity, ValidityIntent validity, UsageScope scope) {
    public GrantItem(String nature, SourceRef source, Quantity quantity, ValidityIntent validity) {
        this(nature, source, quantity, validity, UsageScope.ANY);
    }
    public GrantItem(String nature, SourceRef source, Quantity quantity) {
        this(nature, source, quantity, ValidityIntent.IMMEDIATE_PERMANENT);
    }
    public GrantItem {
        if (nature == null || nature.isBlank() || source == null || quantity == null || validity == null || scope == null) {
            throw new DomainException("INVALID_GRANT_ITEM");
        }
        if (quantity.units() == 0) {
            throw new DomainException("NON_POSITIVE_ASSET");
        }
    }
}
