package io.github.valuetodays.points.marketing.domain;

import java.math.BigInteger;
import static io.github.valuetodays.points.marketing.domain.RewardCalculation.Status.*;

/** Exact, side-effect-free marketing reward calculation. */
public final class RewardCalculator {
    public RewardCalculation calculate(RewardPolicy policy,PaidAmount paid,int accountScale) {
        if (policy == null) {
            throw new CampaignException("INVALID_REWARD_POLICY");
        }
        if (policy.pointsScale() != accountScale) {
            throw new EventException("REWARD_SCALE_MISMATCH");
        }
        return switch (policy) {
            case RewardPolicy.Fixed fixed -> new RewardCalculation(REWARD,fixed.units(),fixed.pointsScale());
            case RewardPolicy.Proportional proportional -> proportional(proportional,paid);
        };
    }

    private static RewardCalculation proportional(RewardPolicy.Proportional policy,PaidAmount paid) {
        if (paid == null) {
            throw new EventException("INVALID_PAID_AMOUNT");
        }
        if (!policy.currency().equals(paid.currency())) {
            throw new EventException("PAYMENT_CURRENCY_MISMATCH");
        }
        if (policy.paymentScale() != paid.scale()) {
            throw new EventException("PAYMENT_SCALE_MISMATCH");
        }
        int scale=policy.pointsScale();
        if (paid.units() < policy.minimumPaidUnits()) {
            return new RewardCalculation(BELOW_MINIMUM,0,scale);
        }
        // Convert whole payment currency units to whole points, then to point minimum units.
        // All factors are non-negative; exact integer division performs the one required floor.
        var numerator=BigInteger.valueOf(paid.units()).multiply(BigInteger.valueOf(policy.numerator()))
                .multiply(BigInteger.TEN.pow(scale));
        var denominator=BigInteger.valueOf(policy.denominator()).multiply(BigInteger.TEN.pow(paid.scale()));
        var units=numerator.divide(denominator);
        if (policy.maximumRewardUnits() != null) {
            units=units.min(BigInteger.valueOf(policy.maximumRewardUnits()));
        }
        if (units.signum() == 0) {
            return new RewardCalculation(ZERO_REWARD,0,scale);
        }
        try {
            return new RewardCalculation(REWARD,units.longValueExact(),scale);
        } catch (ArithmeticException ex) {
            throw new CampaignException("REWARD_OVERFLOW");
        }
    }
}
