package io.github.valuetodays.points.marketing.domain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

/** Select already qualified candidates for one fact and beneficiary, before budget reservation. */
public final class RewardSelector {
    /** Null exclusiveGroup means explicitly stackable. Other group names are exact, case-sensitive IDs. */
    public record Candidate(BusinessEvent.FactIdentity fact,String beneficiaryId,String campaignId,
                            String exclusiveGroup,int priority) {
        public Candidate {
            if (fact==null || blank(fact.domain()) || blank(fact.factId()) || blank(beneficiaryId)
                    || blank(campaignId) || exclusiveGroup!=null && blank(exclusiveGroup)) {
                throw new CampaignException("INVALID_REWARD_CANDIDATE");
            }
        }
    }

    private static final Comparator<Candidate> WINNER_ORDER=Comparator.comparingInt(Candidate::priority).reversed()
            .thenComparing(Candidate::campaignId);

    public List<Candidate> select(List<Candidate> candidates) {
        if (candidates==null || candidates.stream().anyMatch(java.util.Objects::isNull)) {
            throw new CampaignException("INVALID_REWARD_CANDIDATE");
        }
        if (candidates.isEmpty()) {
            return List.of();
        }
        var first=candidates.getFirst();
        var seen=new HashSet<String>();
        var selected=new ArrayList<Candidate>();
        var winners=new HashMap<String,Candidate>();
        for (var candidate:candidates) {
            if (!first.fact().equals(candidate.fact()) || !first.beneficiaryId().equals(candidate.beneficiaryId())) {
                throw new CampaignException("REWARD_SELECTION_SCOPE_MISMATCH");
            }
            if (!seen.add(candidate.campaignId())) {
                throw new CampaignException("DUPLICATE_REWARD_CANDIDATE");
            }
            if (candidate.exclusiveGroup()==null) {
                selected.add(candidate);
            } else {
                winners.merge(candidate.exclusiveGroup(),candidate,(a,b)->WINNER_ORDER.compare(a,b)<=0?a:b);
            }
        }
        selected.addAll(winners.values());
        return selected.stream().sorted(Comparator.comparing(Candidate::campaignId)).toList();
    }

    private static boolean blank(String value) {
        return value==null || value.isBlank();
    }
}
