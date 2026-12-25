package io.github.valuetodays.points.marketing.domain;

import io.github.valuetodays.points.domain.Quantity;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.valuetodays.points.marketing.domain.FrequencyParticipation.State.*;

class BudgetEvaluatorTest {
    private final BudgetEvaluator evaluator=new BudgetEvaluator();
    private static BudgetEvaluator.Occupation occupation(long units,FrequencyParticipation.State state) {
        return new BudgetEvaluator.Occupation(new Quantity(units,2),state);
    }
    private BudgetEvaluator.Assessment assess(Long maximum,long requested,List<BudgetEvaluator.Occupation> history) {
        return evaluator.assess(maximum,2,new Quantity(requested,2),history);
    }

    @Test void exactRemainingBudgetIsAvailableButNotPartiallyGranted() {
        var history=List.of(occupation(60,PENDING));
        assertEquals(new BudgetEvaluator.Assessment(60,40L,true),assess(100L,40,history));
        assertEquals(new BudgetEvaluator.Assessment(60,40L,false),assess(100L,41,history));
    }

    @Test void pendingUnknownAndSuccessfulCountWhileFinalNoDeliveryDoesNot() {
        var history=List.of(occupation(10,PENDING),occupation(20,UNKNOWN),occupation(30,SUCCEEDED),
                occupation(1000,FAILED_FINAL));
        assertEquals(new BudgetEvaluator.Assessment(60,40L,true),assess(100L,40,history));
    }

    @Test void zeroBudgetAllowsNoPositiveReward() {
        assertEquals(new BudgetEvaluator.Assessment(0,0L,false),assess(0L,1,List.of()));
    }

    @Test void unlimitedDoesNotInventAnArtificialCap() {
        assertEquals(new BudgetEvaluator.Assessment(10,null,true),assess(null,Long.MAX_VALUE-10,List.of(occupation(10,UNKNOWN))));
    }

    @Test void unlimitedStillRejectsProspectiveOverflow() {
        assertEquals("BUDGET_OVERFLOW",assertThrows(CampaignException.class,
                ()->assess(null,1,List.of(occupation(Long.MAX_VALUE,SUCCEEDED)))).code());
    }

    @Test void accumulatedOccupiedOverflowIsRejectedEvenWhenUnlimited() {
        assertEquals("BUDGET_OVERFLOW",assertThrows(CampaignException.class,
                ()->assess(null,1,List.of(occupation(Long.MAX_VALUE,SUCCEEDED),occupation(1,PENDING)))).code());
    }

    @Test void boundedShortageCannotOverflowTheAddition() {
        assertEquals(new BudgetEvaluator.Assessment(Long.MAX_VALUE,0L,false),
                assess(Long.MAX_VALUE,Long.MAX_VALUE,List.of(occupation(Long.MAX_VALUE,UNKNOWN))));
    }

    @Test void loweringBelowOccupiedAndInvalidLimitsAreRejected() {
        assertEquals("BUDGET_BELOW_OCCUPIED",assertThrows(CampaignException.class,
                ()->assess(39L,1,List.of(occupation(40,SUCCEEDED)))).code());
        assertEquals("INVALID_BUDGET",assertThrows(CampaignException.class,()->assess(-1L,1,List.of())).code());
    }

    @Test void noZeroRewardOrMismatchedScale() {
        assertEquals("INVALID_BUDGET_REQUEST",assertThrows(CampaignException.class,()->assess(100L,0,List.of())).code());
        assertEquals("BUDGET_SCALE_MISMATCH",assertThrows(CampaignException.class,
                ()->evaluator.assess(100L,2,new Quantity(1,0),List.of())).code());
        assertEquals("BUDGET_SCALE_MISMATCH",assertThrows(CampaignException.class,
                ()->assess(100L,1,List.of(new BudgetEvaluator.Occupation(new Quantity(1,0),FAILED_FINAL)))).code());
    }

    @Test void invalidHistoryCannotBeSilentlyOmitted() {
        assertEquals("INVALID_BUDGET_HISTORY",assertThrows(CampaignException.class,()->assess(100L,1,null)).code());
        assertEquals("INVALID_BUDGET_HISTORY",assertThrows(CampaignException.class,
                ()->assess(100L,1,List.of(occupation(0,PENDING)))).code());
        assertEquals("INVALID_BUDGET_HISTORY",assertThrows(CampaignException.class,
                ()->assess(100L,1,List.of(occupation(10,null)))).code());
    }
}
