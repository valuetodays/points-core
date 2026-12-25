package io.github.valuetodays.points.marketing.domain;

public final class EventException extends RuntimeException {
    private final String code;

    public EventException(String code) {
        super(code);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
