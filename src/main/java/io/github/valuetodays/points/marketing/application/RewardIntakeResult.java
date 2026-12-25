package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.QualificationResult;
import java.util.List;

/** Frozen selected rewards, including budget rejections; PENDING is not a core grant. */
public record RewardIntakeResult(QualificationResult qualification,List<Selection> selections) {
    public RewardIntakeResult {
        selections=List.copyOf(selections);
    }
    public enum State { PENDING, BUDGET_INSUFFICIENT, UNKNOWN, SUCCEEDED, FAILED_FINAL }
    public record Selection(RewardPlanner.Plan plan,State state) {}
}
