package io.github.valuetodays.points.referral.domain;

public final class ReferralException extends RuntimeException {
    private final String code;

    public ReferralException(String code) {
        super(code);
        this.code=code;
    }

    public String code() {
        return code;
    }
}
