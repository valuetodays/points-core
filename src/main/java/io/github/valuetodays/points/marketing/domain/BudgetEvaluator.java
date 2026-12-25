package io.github.valuetodays.points.marketing.domain;

import io.github.valuetodays.points.domain.Quantity;
import java.util.List;

/** Pure assessment of one campaign's trusted participation history. */
public final class BudgetEvaluator {
    public record Occupation(Quantity quantity,FrequencyParticipation.State state) {}
    public record Assessment(long used,Long remaining,boolean available) {}

    public Assessment assess(Long maximum,int scale,Quantity requested,List<Occupation> history) {
        throw new UnsupportedOperationException("Budget assessment not implemented");
    }
}
