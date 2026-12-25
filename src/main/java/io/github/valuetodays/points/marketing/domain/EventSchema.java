package io.github.valuetodays.points.marketing.domain;

import java.util.Map;

/** Registered attribute types, independent of any particular external business. */
public record EventSchema(String eventType, int version, String factDomain, Map<String, Field> fields) {
    public enum Kind { TEXT, BOOLEAN, INTEGER }
    public record Field(Kind kind, boolean required) {}

    public EventSchema {
        fields = Map.copyOf(fields);
    }
}
