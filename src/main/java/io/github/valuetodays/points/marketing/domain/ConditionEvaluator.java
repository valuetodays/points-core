package io.github.valuetodays.points.marketing.domain;

import java.util.Map;

/**
 * Pure, bounded validation and evaluation of a closed condition vocabulary.
 * No I/O, reflection, implicit coercion or external business inference.
 */
public final class ConditionEvaluator {
    private static final int MAX_DEPTH = 16;
    private static final int MAX_NODES = 128;
    private static final int MAX_OPERANDS = 128;

    /** Validate the whole tree against a registered event schema, without an event. */
    public void validate(EventSchema schema, Condition condition) {
        if (schema == null || schema.eventType() == null || schema.eventType().isBlank()
                || schema.version() <= 0 || schema.factDomain() == null || schema.factDomain().isBlank()) {
            throw new EventException("INVALID_EVENT_SCHEMA");
        }
        for (var entry : schema.fields().entrySet()) {
            if (entry.getKey().isBlank() || entry.getValue().kind() == null) {
                throw new EventException("INVALID_EVENT_SCHEMA");
            }
        }
        validateNode(schema, condition, 1, new int[1]);
    }

    /** Evaluate an internal fact snapshot; this does not authorize or persist an event. */
    public boolean evaluate(EventSchema schema, Condition condition, BusinessEvent event) {
        validate(schema, condition);
        if (event == null || !schema.eventType().equals(event.eventType())
                || schema.version() != event.schemaVersion() || event.fact() == null
                || !schema.factDomain().equals(event.fact().domain())) {
            throw new EventException("CONDITION_SCHEMA_MISMATCH");
        }
        validateAttributes(schema, event.attributes());
        return evaluateNode(condition, event.attributes());
    }

    private static void validateNode(EventSchema schema, Condition node, int depth, int[] count) {
        if (depth > MAX_DEPTH || ++count[0] > MAX_NODES) {
            throw new EventException("CONDITION_LIMIT_EXCEEDED");
        }
        if (node == null) {
            throw new EventException("INVALID_CONDITION");
        }
        switch (node) {
            case Condition.Group group -> {
                if (group.junction() == null || group.children().isEmpty()) {
                    throw new EventException("INVALID_CONDITION_GROUP");
                }
                for (var child : group.children()) {
                    validateNode(schema, child, depth + 1, count);
                }
            }
            case Condition.Comparison comparison -> validateComparison(schema, comparison);
        }
    }

    private static void validateComparison(EventSchema schema, Condition.Comparison comparison) {
        if (comparison.attribute() == null || !schema.fields().containsKey(comparison.attribute())) {
            throw new EventException("UNKNOWN_CONDITION_ATTRIBUTE");
        }
        var operands = comparison.operands();
        if (operands.size() > MAX_OPERANDS) {
            throw new EventException("CONDITION_LIMIT_EXCEEDED");
        }
        if (comparison.operator() == null) {
            throw new EventException("INVALID_CONDITION_OPERATOR");
        }
        var kind = schema.fields().get(comparison.attribute()).kind();
        for (var operand : operands) {
            if (!validType(kind, operand)) {
                throw new EventException("INVALID_CONDITION_OPERAND");
            }
        }
        boolean valid = switch (comparison.operator()) {
            case EQ -> operands.size() == 1;
            case IN -> !operands.isEmpty();
            case BETWEEN -> kind == EventSchema.Kind.INTEGER && operands.size() == 2
                    && (Long) operands.get(0) <= (Long) operands.get(1);
        };
        if (!valid) {
            throw new EventException("INVALID_CONDITION_OPERAND");
        }
    }

    private static boolean validType(EventSchema.Kind kind, Object value) {
        return switch (kind) {
            case TEXT -> value instanceof String;
            case BOOLEAN -> value instanceof Boolean;
            case INTEGER -> value instanceof Long;
        };
    }

    private static void validateAttributes(EventSchema schema, Map<String,Object> attributes) {
        for (var name : attributes.keySet()) {
            if (!schema.fields().containsKey(name)) {
                throw new EventException("UNKNOWN_EVENT_ATTRIBUTE");
            }
        }
        for (var entry : schema.fields().entrySet()) {
            if (entry.getValue().required() && !attributes.containsKey(entry.getKey())) {
                throw new EventException("MISSING_EVENT_ATTRIBUTE");
            }
        }
        for (var entry : attributes.entrySet()) {
            if (!validType(schema.fields().get(entry.getKey()).kind(), entry.getValue())) {
                throw new EventException("INVALID_EVENT_ATTRIBUTE");
            }
        }
    }

    private static boolean evaluateNode(Condition node, Map<String,Object> attributes) {
        return switch (node) {
            case Condition.Group group -> {
                boolean and = group.junction() == Condition.Junction.AND;
                boolean result = and;
                // Evaluate every branch: a missing referenced fact must never be hidden
                // by boolean short-circuiting.
                for (var child : group.children()) {
                    boolean matched = evaluateNode(child, attributes);
                    result = and ? result && matched : result || matched;
                }
                yield result;
            }
            case Condition.Comparison comparison -> {
                if (!attributes.containsKey(comparison.attribute())) {
                    throw new EventException("MISSING_CONDITION_ATTRIBUTE");
                }
                Object actual = attributes.get(comparison.attribute());
                var operands = comparison.operands();
                yield switch (comparison.operator()) {
                    case EQ -> actual.equals(operands.getFirst());
                    case IN -> operands.contains(actual);
                    case BETWEEN -> (Long) actual >= (Long) operands.get(0)
                            && (Long) actual <= (Long) operands.get(1);
                };
            }
        };
    }
}
