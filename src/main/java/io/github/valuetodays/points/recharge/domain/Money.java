package io.github.valuetodays.points.recharge.domain;

/** Positive amount denominated in an explicit currency and exact minimum units. */
public record Money(String currency, long units, int scale) {
    public Money {
        if (currency == null || currency.isBlank() || !currency.equals(currency.strip())
                || units <= 0 || scale < 0 || scale > 18) {
            throw new RechargeException("INVALID_MONEY");
        }
    }

    public void requireUnit(String expectedCurrency, int expectedScale) {
        if (!currency.equals(expectedCurrency) || scale != expectedScale) {
            throw new RechargeException("PAYMENT_UNIT_MISMATCH");
        }
    }
}
