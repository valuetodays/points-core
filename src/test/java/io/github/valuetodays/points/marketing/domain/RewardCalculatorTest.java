package io.github.valuetodays.points.marketing.domain;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.valuetodays.points.marketing.domain.RewardCalculation.Status.*;

class RewardCalculatorTest {
    private final RewardCalculator calculator=new RewardCalculator();

    private static RewardPolicy.Proportional policy(int pointScale,long numerator,long denominator,long minimum,Long cap) {
        return new RewardPolicy.Proportional("CNY",2,pointScale,numerator,denominator,minimum,cap);
    }

    private RewardCalculation calculate(RewardPolicy policy,long paid,int scale) {
        return calculator.calculate(policy,new PaidAmount("CNY",2,paid),scale);
    }

    @Test void fixedQuantityUsesExactUnitsAndNoPayment() {
        var actual=calculator.calculate(new RewardPolicy.Fixed(12345,2),null,2);
        assertEquals(new RewardCalculation(REWARD,12345,2),actual);
        assertTrue(actual.hasReward());
    }

    @Test void ratioUsesWholeCurrencyAndPointUnitsWithDifferentScales() {
        // 12.34 CNY * 2.5 points/CNY = 30.85 points.
        assertEquals(new RewardCalculation(REWARD,3085,2),calculate(policy(2,5,2,0,null),1234,2));
        // 12.34 * 2.5, at three decimal places.
        assertEquals(new RewardCalculation(REWARD,30850,3),calculate(policy(3,5,2,0,null),1234,3));
    }

    @Test void thresholdIsInclusiveAndCheckedBeforeCap() {
        var p=policy(0,2,1,1000,10L);
        assertEquals(new RewardCalculation(BELOW_MINIMUM,0,0),calculate(p,999,0));
        assertEquals(new RewardCalculation(REWARD,10,0),calculate(p,1000,0));
        assertEquals(new RewardCalculation(REWARD,10,0),calculate(p,1001,0));
    }

    @Test void floorOnceAtFinalMinimumUnitAndNeverRoundUp() {
        assertEquals(new RewardCalculation(REWARD,333,2),calculate(policy(2,1,3,0,null),1000,2));
        assertEquals(new RewardCalculation(REWARD,1,0),calculate(policy(0,1,3,0,null),599,0));
    }

    @Test void zeroPaymentAndFractionalZeroAreNotReward() {
        var p=policy(0,1,3,0,null);
        for (long paid:new long[]{0,1,299}) {
            var result=calculate(p,paid,0);
            assertEquals(new RewardCalculation(ZERO_REWARD,0,0),result);
            assertFalse(result.hasReward());
        }
    }

    @Test void capAppliesAfterFloorAndCanBoundHugeIntermediate() {
        var p=policy(18,Long.MAX_VALUE,1,0,42L);
        assertEquals(new RewardCalculation(REWARD,42,18),calculate(p,Long.MAX_VALUE,18));
        assertEquals(new RewardCalculation(REWARD,3,0),calculate(policy(0,1,3,0,3L),1199,0));
    }

    @Test void exactLongBoundaryAndIntermediateProductsDoNotOverflow() {
        var p=new RewardPolicy.Proportional("CNY",18,18,Long.MAX_VALUE,Long.MAX_VALUE,0,null);
        var result=calculator.calculate(p,new PaidAmount("CNY",18,Long.MAX_VALUE),18);
        assertEquals(new RewardCalculation(REWARD,Long.MAX_VALUE,18),result);
        assertEquals(new RewardCalculation(REWARD,Long.MAX_VALUE,18),
                calculator.calculate(new RewardPolicy.Fixed(Long.MAX_VALUE,18),null,18));
    }

    @Test void finalOutOfRangeRejectedRatherThanWrapped() {
        assertEquals("REWARD_OVERFLOW",assertThrows(CampaignException.class,
                ()->calculate(policy(18,Long.MAX_VALUE,1,0,null),Long.MAX_VALUE,18)).code());
    }

    @Test void mismatchedCurrencyOrPaymentScaleRejectedEvenBelowThreshold() {
        var p=policy(0,1,1,1000,null);
        assertEquals("PAYMENT_CURRENCY_MISMATCH",assertThrows(EventException.class,
                ()->calculator.calculate(p,new PaidAmount("USD",2,1),0)).code());
        assertEquals("PAYMENT_SCALE_MISMATCH",assertThrows(EventException.class,
                ()->calculator.calculate(p,new PaidAmount("CNY",3,1),0)).code());
    }

    @Test void pointScaleMismatchRejectedForBothKinds() {
        assertEquals("REWARD_SCALE_MISMATCH",assertThrows(EventException.class,
                ()->calculator.calculate(new RewardPolicy.Fixed(1,0),null,1)).code());
        assertEquals("REWARD_SCALE_MISMATCH",assertThrows(EventException.class,
                ()->calculate(policy(2,1,1,0,null),100,0)).code());
    }

    @Test void invalidPolicyRejected() {
        for (Runnable action:List.<Runnable>of(
                ()->new RewardPolicy.Fixed(0,0), ()->new RewardPolicy.Fixed(-1,0),
                ()->new RewardPolicy.Fixed(1,19), ()->policy(-1,1,1,0,null),
                ()->policy(0,0,1,0,null), ()->policy(0,1,0,0,null),
                ()->policy(0,1,-1,0,null), ()->policy(0,1,1,-1,null),
                ()->policy(0,1,1,0,0L), ()->policy(0,1,1,0,-1L),
                ()->new RewardPolicy.Proportional("",2,0,1,1,0,null),
                ()->new RewardPolicy.Proportional("CNY",19,0,1,1,0,null))) {
            assertEquals("INVALID_REWARD_POLICY",assertThrows(CampaignException.class,action::run).code());
        }
    }

    @Test void missingOrMalformedPaymentRejected() {
        assertEquals("INVALID_PAID_AMOUNT",assertThrows(EventException.class,()->new PaidAmount("CNY",2,-1)).code());
        assertEquals("INVALID_PAID_AMOUNT",assertThrows(EventException.class,()->new PaidAmount(null,2,1)).code());
        assertEquals("INVALID_PAID_AMOUNT",assertThrows(EventException.class,()->new PaidAmount("CNY",-1,1)).code());
        assertEquals("INVALID_PAID_AMOUNT",assertThrows(EventException.class,
                ()->calculator.calculate(policy(0,1,1,0,null),null,0)).code());
    }

    @Test void nullPolicyAndInvalidTargetScaleRejected() {
        assertEquals("INVALID_REWARD_POLICY",assertThrows(CampaignException.class,
                ()->calculator.calculate(null,null,0)).code());
        assertEquals("REWARD_SCALE_MISMATCH",assertThrows(EventException.class,
                ()->calculator.calculate(new RewardPolicy.Fixed(1,0),null,-1)).code());
    }
}
