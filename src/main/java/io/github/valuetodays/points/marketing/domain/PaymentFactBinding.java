package io.github.valuetodays.points.marketing.domain;

/** Explicit trusted payment schema and field roles, not inferred from names. */
public record PaymentFactBinding(EventSchema schema,String unitsAttribute,String currencyAttribute,String scaleAttribute) {
    public PaidAmount extract(BusinessEvent event,EventSchema verifiedSchema) {
        throw new UnsupportedOperationException("RED: trusted payment binding");
    }
}
