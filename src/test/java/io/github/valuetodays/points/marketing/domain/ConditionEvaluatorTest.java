package io.github.valuetodays.points.marketing.domain;

import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.valuetodays.points.marketing.domain.Condition.Operator.*;
import static io.github.valuetodays.points.marketing.domain.Condition.Junction.*;

class ConditionEvaluatorTest {
    private final EventSchema schema = new EventSchema("payment.confirmed", 1, "payments", Map.of(
            "units", new EventSchema.Field(EventSchema.Kind.INTEGER, true),
            "currency", new EventSchema.Field(EventSchema.Kind.TEXT, true),
            "first", new EventSchema.Field(EventSchema.Kind.BOOLEAN, false)));
    private final ConditionEvaluator evaluator = new ConditionEvaluator();

    private static Condition.Comparison cmp(String field, Condition.Operator op, Object... values) {
        return new Condition.Comparison(field, op, List.of(values));
    }

    private static Condition.Group group(Condition.Junction op, Condition... children) {
        return new Condition.Group(op, List.of(children));
    }

    private static BusinessEvent event(Map<String,Object> attrs) {
        return event("payment.confirmed", 1, attrs);
    }

    private static BusinessEvent event(String type, int version, Map<String,Object> attrs) {
        return new BusinessEvent(new BusinessEvent.MessageIdentity("source", "m"),
                new BusinessEvent.FactIdentity("payments", "f"), type, version,
                Instant.EPOCH, Instant.EPOCH, "s", "b", "a", attrs);
    }

    private static BusinessEvent payment(long units, String currency, boolean first) {
        return event(Map.of("units", units, "currency", currency, "first", first));
    }

    private void error(String code, Runnable action) {
        assertEquals(code, assertThrows(EventException.class, action::run).code());
    }

    @Test void equalityIsExactAndTyped() {
        assertTrue(evaluator.evaluate(schema, cmp("currency", EQ, "CNY"), payment(1,"CNY",true)));
        assertFalse(evaluator.evaluate(schema, cmp("currency", EQ, "CNY"), payment(1,"cny",true)));
        assertTrue(evaluator.evaluate(schema, cmp("first", EQ, true), payment(1,"CNY",true)));
        assertFalse(evaluator.evaluate(schema, cmp("first", EQ, true), payment(1,"CNY",false)));
    }

    @Test void membershipAndIntegerRangeAreExact() {
        assertTrue(evaluator.evaluate(schema, cmp("currency", IN, "CNY","USD"), payment(1,"USD",true)));
        assertFalse(evaluator.evaluate(schema, cmp("currency", IN, "CNY","USD"), payment(1,"JPY",true)));
        var range = cmp("units", BETWEEN, Long.MIN_VALUE, Long.MAX_VALUE);
        assertTrue(evaluator.evaluate(schema, range, payment(Long.MIN_VALUE,"CNY",true)));
        assertTrue(evaluator.evaluate(schema, range, payment(Long.MAX_VALUE,"CNY",true)));
        var narrow = cmp("units", BETWEEN, 9_007_199_254_740_993L, 9_007_199_254_740_994L);
        assertFalse(evaluator.evaluate(schema, narrow, payment(9_007_199_254_740_992L,"CNY",true)));
        assertTrue(evaluator.evaluate(schema, narrow, payment(9_007_199_254_740_993L,"CNY",true)));
        assertTrue(evaluator.evaluate(schema, narrow, payment(9_007_199_254_740_994L,"CNY",true)));
        assertFalse(evaluator.evaluate(schema, narrow, payment(9_007_199_254_740_995L,"CNY",true)));
        assertTrue(evaluator.evaluate(schema, cmp("units", IN, 1L, 2L), payment(2,"CNY",true)));
    }

    @Test void nestedAndOr() {
        var rule = group(AND, cmp("first", EQ, true),
                group(OR, cmp("currency", EQ, "CNY"), cmp("units", BETWEEN, 10L, 20L)));
        assertTrue(evaluator.evaluate(schema, rule, payment(12,"USD",true)));
        assertTrue(evaluator.evaluate(schema, rule, payment(2,"CNY",true)));
        assertFalse(evaluator.evaluate(schema, rule, payment(2,"USD",true)));
        assertFalse(evaluator.evaluate(schema, rule, payment(12,"USD",false)));
    }

    @Test void unknownFieldAndInvalidHiddenBranchRejectedBeforeEvaluation() {
        error("UNKNOWN_CONDITION_ATTRIBUTE", () -> evaluator.validate(schema, cmp("script", EQ, "x")));
        var rule = group(OR, cmp("currency", EQ, "CNY"), cmp("units", EQ, "10"));
        error("INVALID_CONDITION_OPERAND", () -> evaluator.evaluate(schema, rule, payment(1,"CNY",true)));
        error("UNKNOWN_CONDITION_ATTRIBUTE", () -> evaluator.validate(schema, group(AND,
                cmp("first", EQ,false), cmp("missing", EQ, true))));
    }

    @Test void invalidArityAndRangeRejected() {
        for (var invalid : List.of(cmp("units", EQ), cmp("units", EQ, 1L,2L),
                cmp("units", IN), cmp("units", BETWEEN, 1L), cmp("units", BETWEEN, 2L,1L),
                cmp("currency", BETWEEN, "A","Z"), cmp("first", BETWEEN, false,true))) {
            error("INVALID_CONDITION_OPERAND", () -> evaluator.validate(schema,invalid));
        }
        error("INVALID_CONDITION_GROUP", () -> evaluator.validate(schema, group(AND)));
        error("INVALID_CONDITION_GROUP", () -> evaluator.validate(schema, group(OR)));
    }

    @Test void noImplicitTypeConversion() {
        for (var value : List.of(1, 1.0, "1", true)) {
            error("INVALID_CONDITION_OPERAND", () -> evaluator.validate(schema, cmp("units", EQ,value)));
        }
        error("INVALID_CONDITION_OPERAND", () -> evaluator.validate(schema,cmp("first",IN,true,"true")));
    }

    @Test void missingReferencedOptionalFactCannotBeHiddenByOrOrAnd() {
        var missing = event(Map.of("units", 1L,"currency","CNY"));
        error("MISSING_CONDITION_ATTRIBUTE", () -> evaluator.evaluate(schema,
                group(OR, cmp("currency", EQ,"CNY"), cmp("first", EQ,true)), missing));
        error("MISSING_CONDITION_ATTRIBUTE", () -> evaluator.evaluate(schema,
                group(AND, cmp("currency", EQ,"USD"), cmp("first", EQ,true)), missing));
        assertTrue(evaluator.evaluate(schema,cmp("units",EQ,1L),missing));
    }

    @Test void invalidEventAttributesAndSchemaMismatchRejected() {
        var rule = cmp("currency", EQ,"CNY");
        error("INVALID_EVENT_ATTRIBUTE", () -> evaluator.evaluate(schema,rule,event(Map.of("units","1","currency","CNY"))));
        error("MISSING_EVENT_ATTRIBUTE", () -> evaluator.evaluate(schema,rule,event(Map.of("currency","CNY"))));
        error("UNKNOWN_EVENT_ATTRIBUTE", () -> evaluator.evaluate(schema,rule,event(Map.of("units",1L,"currency","CNY","x",true))));
        error("CONDITION_SCHEMA_MISMATCH", () -> evaluator.evaluate(schema,rule,event("payment.confirmed",2,Map.of("units",1L,"currency","CNY"))));
        error("CONDITION_SCHEMA_MISMATCH", () -> evaluator.evaluate(schema,rule,event("other",1,Map.of("units",1L,"currency","CNY"))));
    }

    @Test void boundedTreeAndOperands() {
        Condition deep = cmp("units", EQ,1L);
        for (int i = 0; i < 16; i++) {
            deep = group(AND, deep);
        }
        var tooDeep = deep;
        error("CONDITION_LIMIT_EXCEEDED", () -> evaluator.validate(schema,tooDeep));
        var wide = new Condition.Group(AND, Collections.nCopies(128,cmp("units",EQ,1L)));
        error("CONDITION_LIMIT_EXCEEDED", () -> evaluator.validate(schema,wide));
        var operands = new Condition.Comparison("units", IN, Collections.nCopies(129,1L));
        error("CONDITION_LIMIT_EXCEEDED", () -> evaluator.validate(schema,operands));
    }

    @Test void successfulValidationIndependentOfEvent() {
        evaluator.validate(schema,group(OR, cmp("first", EQ,true),cmp("units", BETWEEN,1L,1L)));
        assertTrue(evaluator.evaluate(schema,cmp("units",BETWEEN,1L,1L),payment(1,"CNY",false)));
    }
}
