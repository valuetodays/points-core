package io.github.valuetodays.points.marketing.domain;

public final class CampaignException extends RuntimeException {
    private final String code;

    public CampaignException(String code) {
        super(code);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
