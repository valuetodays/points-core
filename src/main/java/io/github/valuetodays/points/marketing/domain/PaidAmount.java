package io.github.valuetodays.points.marketing.domain;

/** Exact monetary input from a trusted payment fact; not an account balance or proof of payment. */
public record PaidAmount(String currency,int scale,long units) {
    public PaidAmount {
        if (currency == null || currency.isBlank() || scale < 0 || scale > 18 || units < 0) {
            throw new EventException("INVALID_PAID_AMOUNT");
        }
    }
}
