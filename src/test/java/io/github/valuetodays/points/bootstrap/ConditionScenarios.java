package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.valuetodays.points.marketing.domain.*;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class ConditionScenarios {
    private ConditionScenarios() {}

    static void execute(ScenarioRunner.Scenario scenario) {
        fields(scenario.given(), Set.of("condition","attributes"));
        fields(scenario.then(),Set.of("result"));
        var schema = new EventSchema("payment.confirmed",1,"payments",Map.of(
                "units", new EventSchema.Field(EventSchema.Kind.INTEGER,true),
                "currency", new EventSchema.Field(EventSchema.Kind.TEXT,true),
                "first", new EventSchema.Field(EventSchema.Kind.BOOLEAN,false)));
        var attrs = new HashMap<String,Object>();
        var node = scenario.given().required("attributes");
        if (!node.isObject()) {
            throw new IllegalArgumentException("Expected attributes object");
        }
        node.fields().forEachRemaining(entry -> attrs.put(entry.getKey(), scalar(entry.getValue())));
        var rule = condition(scenario.given().required("condition"));
        var event = new BusinessEvent(new BusinessEvent.MessageIdentity("source","m"),
                new BusinessEvent.FactIdentity("payments","f"),"payment.confirmed",1,
                Instant.EPOCH,Instant.EPOCH,"s","b","a",attrs);
        String result;
        try {
            result = new ConditionEvaluator().evaluate(schema,rule,event) ? "MATCHED" : "NOT_MATCHED";
        } catch (EventException e) {
            result = e.code();
        }
        assertEquals(text(scenario.then().required("result")),result);
    }

    private static Condition condition(JsonNode node) {
        var op = text(node.required("op"));
        if (op.equals("AND") || op.equals("OR")) {
            fields(node,Set.of("op","children"));
            var children = new ArrayList<Condition>();
            for (var child : array(node.required("children"))) {
                children.add(condition(child));
            }
            return new Condition.Group(Condition.Junction.valueOf(op),children);
        }
        fields(node,Set.of("op","attribute","operands"));
        var values = new ArrayList<Object>();
        for (var operand : array(node.required("operands"))) {
            values.add(scalar(operand));
        }
        return new Condition.Comparison(text(node.required("attribute")),Condition.Operator.valueOf(op),values);
    }

    private static Object scalar(JsonNode node) {
        if (node.isIntegralNumber() && node.canConvertToLong()) {
            return node.longValue();
        }
        if (node.isTextual()) {
            return node.textValue();
        }
        if (node.isBoolean()) {
            return node.booleanValue();
        }
        throw new IllegalArgumentException("Expected scalar");
    }

    private static JsonNode array(JsonNode node) {
        if (!node.isArray()) {
            throw new IllegalArgumentException("Expected array");
        }
        return node;
    }

    private static String text(JsonNode node) {
        if (!node.isTextual()) {
            throw new IllegalArgumentException("Expected text");
        }
        return node.textValue();
    }

    private static void fields(JsonNode node, Set<String> expected) {
        var keys = new HashSet<String>();
        node.fieldNames().forEachRemaining(keys::add);
        if (!node.isObject() || !keys.equals(expected)) {
            throw new IllegalArgumentException("Unexpected fields " + keys);
        }
    }
}
