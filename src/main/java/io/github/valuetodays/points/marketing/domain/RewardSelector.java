package io.github.valuetodays.points.marketing.domain;

import java.util.List;

/** Select already qualified candidates for one fact and beneficiary, before budget reservation. */
public final class RewardSelector {
    public record Candidate(BusinessEvent.FactIdentity fact,String beneficiaryId,String campaignId,
                            String exclusiveGroup,int priority) {}

    public List<Candidate> select(List<Candidate> candidates) {
        throw new UnsupportedOperationException("RED: choose stacking and exclusive rewards");
    }
}
