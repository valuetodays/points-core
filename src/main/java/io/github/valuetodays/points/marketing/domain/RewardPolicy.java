package io.github.valuetodays.points.marketing.domain;

/** Reward amount rules. Ratios express whole points per whole payment currency unit. */
public sealed interface RewardPolicy permits RewardPolicy.Fixed,RewardPolicy.Proportional {
    int pointsScale();

    record Fixed(long units,int pointsScale) implements RewardPolicy {}

    record Proportional(String currency,int paymentScale,int pointsScale,long numerator,long denominator,
                        long minimumPaidUnits,Long maximumRewardUnits) implements RewardPolicy {}
}
