package io.github.valuetodays.points.domain;

public final class DomainException extends IllegalArgumentException {
    private final String code;

    public DomainException(String code) {
        super(code);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
