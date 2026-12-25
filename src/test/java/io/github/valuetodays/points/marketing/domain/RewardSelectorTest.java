package io.github.valuetodays.points.marketing.domain;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RewardSelectorTest {
    private final RewardSelector selector=new RewardSelector();
    private static final BusinessEvent.FactIdentity FACT=new BusinessEvent.FactIdentity("payments","fact");
    private static RewardSelector.Candidate candidate(String id,String group,int priority) {
        return new RewardSelector.Candidate(FACT,"beneficiary",id,group,priority);
    }
    private List<String> selected(RewardSelector.Candidate... values) {
        return selector.select(List.of(values)).stream().map(RewardSelector.Candidate::campaignId).toList();
    }
    @Test void twoExplicitStackingCampaignsBothSelected() {
        assertEquals(List.of("a","b"),selected(candidate("b",null,99),candidate("a",null,1)));
    }
    @Test void higherPriorityWinsRegardlessOfInputOrderAndIntegerBoundary() {
        var low=candidate("a","promo",Integer.MIN_VALUE);
        var high=candidate("z","promo",Integer.MAX_VALUE);
        assertEquals(List.of("z"),selected(low,high));
        assertEquals(List.of("z"),selected(high,low));
    }
    @Test void samePriorityUsesStableCampaignIdNotInputOrder() {
        var a=candidate("a","promo",10);
        var z=candidate("z","promo",10);
        assertEquals(List.of("a"),selected(z,a));
        assertEquals(List.of("a"),selected(a,z));
    }
    @Test void independentGroupsAndStackingCanAllWin() {
        var a=candidate("a","g1",1);
        var b=candidate("b","g1",2);
        var c=candidate("c","g2",1);
        var d=candidate("d",null,0);
        assertEquals(List.of("b","c","d"),selected(d,c,a,b));
    }
    @Test void noCandidatesReturnsEmptyAndSingleCandidatePreserved() {
        assertTrue(selector.select(List.of()).isEmpty());
        var a=candidate("a","solo",0);
        assertEquals(List.of(a),selector.select(List.of(a)));
    }
    @Test void duplicateCampaignRejectedEvenAcrossGroups() {
        assertEquals("DUPLICATE_REWARD_CANDIDATE",assertThrows(CampaignException.class,
                ()->selected(candidate("a","g1",1),candidate("a","g2",2))).code());
    }
    @Test void mixedFactsOrBeneficiariesRejectedInsteadOfCompeting() {
        var a=candidate("a","g",1);
        for (var other:List.of(new RewardSelector.Candidate(new BusinessEvent.FactIdentity("payments","other"),
                "beneficiary","b","g",2),new RewardSelector.Candidate(new BusinessEvent.FactIdentity("other","fact"),
                "beneficiary","b","g",2),new RewardSelector.Candidate(FACT,"other","b","g",2))) {
            assertEquals("REWARD_SELECTION_SCOPE_MISMATCH",assertThrows(CampaignException.class,()->selected(a,other)).code());
        }
    }
    @Test void invalidIdentityOrBlankGroupRejected() {
        for (Runnable action:List.<Runnable>of(
                ()->candidate("","g",0),()->candidate("a"," ",0),
                ()->new RewardSelector.Candidate(null,"beneficiary","a","g",0),
                ()->new RewardSelector.Candidate(FACT,"","a","g",0),
                ()->new RewardSelector.Candidate(new BusinessEvent.FactIdentity("","fact"),"beneficiary","a",null,0))) {
            assertEquals("INVALID_REWARD_CANDIDATE",assertThrows(CampaignException.class,action::run).code());
        }
    }
    @Test void selectionIsImmutableAndContainsOnlyWinnerNotFallback() {
        var winner=candidate("z","g",2);
        var loser=candidate("a","g",1);
        var input=new ArrayList<>(List.of(loser,winner));
        var chosen=selector.select(input);
        input.clear();
        assertEquals(List.of(winner),chosen);
        assertThrows(UnsupportedOperationException.class,chosen::clear);
    }
}
