package io.github.valuetodays.points.domain;

public record OwnerRef(String type, String id) {
    public OwnerRef {
        Identity.require(type);
        Identity.require(id);
    }
}
