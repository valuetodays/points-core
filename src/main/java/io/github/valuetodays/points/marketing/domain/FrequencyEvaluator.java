package io.github.valuetodays.points.marketing.domain;

import java.util.List;

/** Advisory assessment from trusted history; atomic reservation is a later stage. */
public final class FrequencyEvaluator {
    public FrequencyAssessment assess(String campaignId, BusinessEvent candidate, FrequencyPolicy policy,
                                      List<FrequencyParticipation> history) {
        throw new UnsupportedOperationException("MKT-03A1 RED");
    }
}
