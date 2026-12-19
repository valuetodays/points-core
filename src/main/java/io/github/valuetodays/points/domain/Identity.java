package io.github.valuetodays.points.domain;

final class Identity {
    private Identity() {}

    static String require(String value) {
        if (value == null || value.isBlank()) {
            throw new DomainException("INVALID_IDENTITY");
        }
        // Opaque, case-sensitive; no silent trim or normalization.
        return value;
    }
}
