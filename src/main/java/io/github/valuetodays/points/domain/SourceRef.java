package io.github.valuetodays.points.domain;

public record SourceRef(String domain, String type, String reference) {
    public SourceRef {
        Identity.require(domain);
        Identity.require(type);
        Identity.require(reference);
    }
}
