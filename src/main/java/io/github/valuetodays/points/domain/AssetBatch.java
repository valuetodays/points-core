package io.github.valuetodays.points.domain;

/** Original batch attributes only. The mutable lifecycle belongs to subsequent experiments. */
public record AssetBatch(String id, String accountId, String nature, SourceRef source, Quantity originalQuantity) {
    public AssetBatch {
        Identity.require(id);
        Identity.require(accountId);
        Identity.require(nature);
        if (source == null) {
            throw new DomainException("INVALID_SOURCE");
        }
        if (originalQuantity == null || originalQuantity.units() <= 0) {
            throw new DomainException("NON_POSITIVE_ASSET");
        }
    }
}
