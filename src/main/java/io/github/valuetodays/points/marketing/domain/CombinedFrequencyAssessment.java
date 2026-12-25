package io.github.valuetodays.points.marketing.domain;

import java.util.List;

/** Advisory AND of the configured limits, with per-period diagnostics. */
public record CombinedFrequencyAssessment(List<FrequencyAssessment> assessments) {
    public CombinedFrequencyAssessment {
        assessments=List.copyOf(assessments);
    }

    public boolean available() {
        return assessments.stream().allMatch(FrequencyAssessment::available);
    }
}
