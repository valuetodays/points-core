package io.github.valuetodays.points.marketing.domain;

import java.util.HashSet;
import java.util.List;

/** Advisory assessment from trusted history; atomic reservation is a later stage. */
public final class FrequencyEvaluator {
    public CombinedFrequencyAssessment assessAll(String campaignId, BusinessEvent candidate,
                                               List<FrequencyPolicy> policies, List<FrequencyParticipation> history) {
        var problems=FrequencyConfiguration.problems(policies);
        if (!problems.isEmpty()) {
            throw new CampaignException(problems.getFirst());
        }
        // Validate the candidate/history even when no limits are configured.
        validate(campaignId,candidate,history);
        if (policies.isEmpty()) {
            assess(campaignId,candidate,new FrequencyPolicy(FrequencyPolicy.Period.CAMPAIGN,Long.MAX_VALUE,"UTC"),history);
            return new CombinedFrequencyAssessment(List.of());
        }
        return new CombinedFrequencyAssessment(policies.stream().sorted(java.util.Comparator.comparing(FrequencyPolicy::period))
                .map(policy->assess(campaignId,candidate,policy,history)).toList());
    }

    private static void validate(String campaignId,BusinessEvent candidate,List<FrequencyParticipation> history) {
        if (FrequencyParticipation.blank(campaignId) || candidate == null
                || FrequencyParticipation.blank(candidate.beneficiaryId())
                || !FrequencyParticipation.validFact(candidate.fact())) {
            throw new EventException("INVALID_FREQUENCY_CANDIDATE");
        }
        if (history == null) {
            throw new EventException("INVALID_FREQUENCY_HISTORY");
        }
    }

    public FrequencyAssessment assess(String campaignId, BusinessEvent candidate, FrequencyPolicy policy,
                                      List<FrequencyParticipation> history) {
        validate(campaignId,candidate,history);
        if (policy == null) {
            throw new EventException("INVALID_FREQUENCY_CANDIDATE");
        }
        var bucket = policy.bucketStart(candidate.occurredAt());
        var seen = new HashSet<BusinessEvent.FactIdentity>();
        long used = 0;
        for (var entry : history) {
            if (entry == null) {
                throw new EventException("INVALID_FREQUENCY_HISTORY");
            }
            if (!campaignId.equals(entry.campaignId()) || !candidate.beneficiaryId().equals(entry.beneficiaryId())) {
                continue;
            }
            if (candidate.fact().equals(entry.fact())) {
                // Existing facts must use their original persisted reward decision, not recompute.
                throw new EventException("FREQUENCY_FACT_ALREADY_RECORDED");
            }
            if (!seen.add(entry.fact())) {
                throw new EventException("DUPLICATE_FREQUENCY_FACT");
            }
            if (entry.state() != FrequencyParticipation.State.FAILED_FINAL
                    && bucket.equals(policy.bucketStart(entry.occurredAt()))) {
                used = Math.incrementExact(used);
            }
        }
        return new FrequencyAssessment(policy.period(),bucket,used,policy.maximum());
    }
}
