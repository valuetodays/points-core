package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.valuetodays.points.marketing.application.BusinessEventValidator;
import io.github.valuetodays.points.marketing.domain.*;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class BusinessEventScenarios {
    private BusinessEventScenarios() {}

    static void execute(ScenarioRunner.Scenario scenario) {
        var given = scenario.given();
        fields(given, Set.of("source","eventId","factDomain","factId","type","version","at","now",
                "subject","beneficiary","account","attributes"));
        fields(scenario.then(), Set.of("result"));
        var schema = new EventSchema("payment.confirmed", 1, "payments", Map.of(
                "units", new EventSchema.Field(EventSchema.Kind.INTEGER, true),
                "currency", new EventSchema.Field(EventSchema.Kind.TEXT, true)));
        var attrs = new HashMap<String,Object>();
        var node = given.required("attributes");
        if (!node.isObject()) {
            throw new IllegalArgumentException("Expected attributes object");
        }
        node.fields().forEachRemaining(entry -> {
            var value = entry.getValue();
            Object parsed;
            if (value.isIntegralNumber() && value.canConvertToLong()) {
                parsed = value.longValue();
            } else if (value.isTextual()) {
                parsed = value.textValue();
            } else if (value.isBoolean()) {
                parsed = value.booleanValue();
            } else {
                throw new IllegalArgumentException("Unsupported scenario attribute representation");
            }
            attrs.put(entry.getKey(), parsed);
        });
        var version = given.required("version");
        if (!version.isIntegralNumber() || !version.canConvertToInt()) {
            throw new IllegalArgumentException("Expected integer version");
        }
        var input = new EventSubmission(text(given,"eventId"),text(given,"factDomain"),text(given,"factId"),
                text(given,"type"),version.intValue(),Instant.parse(text(given,"at")),text(given,"subject"),
                text(given,"beneficiary"),text(given,"account"),attrs);
        var validator = new BusinessEventValidator((source, event) -> source.equals("payment-service")
                && event.accountId().equals("account-1"), Clock.fixed(Instant.parse(text(given,"now")),ZoneOffset.UTC),
                List.of(schema));
        String result;
        try {
            var verified = validator.validate(text(given,"source"),input);
            result = "VALID:" + verified.message().source() + ":" + verified.message().eventId() + ":" +
                    verified.fact().domain() + ":" + verified.fact().factId() + ":" + verified.attributes().get("units");
        } catch (EventException e) {
            result = e.code();
        }
        assertEquals(text(scenario.then(),"result"),result);
    }

    private static String text(JsonNode node, String key) {
        var value = node.required(key);
        if (!value.isTextual()) {
            throw new IllegalArgumentException("Expected text " + key);
        }
        return value.textValue();
    }

    private static void fields(JsonNode node, Set<String> expected) {
        var keys = new HashSet<String>();
        node.fieldNames().forEachRemaining(keys::add);
        if (!node.isObject() || !keys.equals(expected)) {
            throw new IllegalArgumentException("Unexpected fields " + keys);
        }
    }
}
