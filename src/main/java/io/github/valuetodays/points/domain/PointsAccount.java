package io.github.valuetodays.points.domain;

public record PointsAccount(String id, OwnerRef owner, int scale) {
    public PointsAccount {
        Identity.require(id);
        if (owner == null) {
            throw new DomainException("INVALID_OWNER");
        }
        Quantity.validateScale(scale);
    }

    public AccountStatus status() {
        return AccountStatus.ACTIVE;
    }

    /** Defines the original identity and attributes; not a grant or balance mutation. */
    public AssetBatch defineBatch(String id, String nature, SourceRef source, Quantity quantity) {
        if (quantity == null || quantity.scale() != scale) {
            throw new DomainException("UNIT_MISMATCH");
        }
        return new AssetBatch(id, this.id, nature, source, quantity);
    }
}
