package io.github.valuetodays.points.marketing.domain;

import java.util.List;

/** Closed vocabulary for structured conditions; no executable expressions. */
public sealed interface Condition permits Condition.Comparison, Condition.Group {
    enum Operator { EQ, IN, BETWEEN }
    enum Junction { AND, OR }

    record Comparison(String attribute, Operator operator, List<Object> operands) implements Condition {
        public Comparison {
            operands = List.copyOf(operands);
        }
    }

    record Group(Junction junction, List<Condition> children) implements Condition {
        public Group {
            children = List.copyOf(children);
        }
    }
}
