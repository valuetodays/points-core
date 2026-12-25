package io.github.valuetodays.points.recharge.domain;

public final class RechargeException extends RuntimeException {
    private final String code;

    public RechargeException(String code) {
        super(code);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
