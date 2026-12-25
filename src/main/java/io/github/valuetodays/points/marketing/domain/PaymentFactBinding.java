package io.github.valuetodays.points.marketing.domain;

import static io.github.valuetodays.points.marketing.domain.EventSchema.Kind.*;

/** Explicit trusted payment schema and field roles, not inferred from names. */
public record PaymentFactBinding(EventSchema schema,String unitsAttribute,String currencyAttribute,String scaleAttribute) {
    public PaymentFactBinding {
        if (schema == null || blank(schema.eventType()) || blank(schema.factDomain()) || schema.version() <= 0
                || schema.fields().entrySet().stream().anyMatch(e->blank(e.getKey()) || e.getValue().kind()==null)
                || blank(unitsAttribute) || blank(currencyAttribute) || blank(scaleAttribute)
                || unitsAttribute.equals(currencyAttribute) || unitsAttribute.equals(scaleAttribute) || currencyAttribute.equals(scaleAttribute)
                || !required(schema,unitsAttribute,INTEGER) || !required(schema,currencyAttribute,TEXT)
                || !required(schema,scaleAttribute,INTEGER)) {
            throw new CampaignException("INVALID_PAYMENT_BINDING");
        }
    }

    public PaidAmount extract(BusinessEvent event,EventSchema verifiedSchema) {
        if (!schema.equals(verifiedSchema) || event == null || event.fact()==null
                || !schema.eventType().equals(event.eventType()) || schema.version()!=event.schemaVersion()
                || !schema.factDomain().equals(event.fact().domain())) {
            throw new EventException("PAYMENT_SCHEMA_MISMATCH");
        }
        var attrs=event.attributes();
        if (!(attrs.get(unitsAttribute) instanceof Long units)
                || !(attrs.get(currencyAttribute) instanceof String currency)
                || !(attrs.get(scaleAttribute) instanceof Long scale)
                || scale < 0 || scale > 18) {
            throw new EventException("INVALID_PAID_AMOUNT");
        }
        return new PaidAmount(currency,scale.intValue(),units);
    }

    private static boolean required(EventSchema schema,String name,EventSchema.Kind kind) {
        var field=schema.fields().get(name);
        return field!=null && field.required() && field.kind()==kind;
    }

    private static boolean blank(String text) {
        return text==null || text.isBlank();
    }
}
