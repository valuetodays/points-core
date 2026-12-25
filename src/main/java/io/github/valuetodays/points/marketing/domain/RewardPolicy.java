package io.github.valuetodays.points.marketing.domain;

/** Reward amount rules. Ratios express whole points per whole payment currency unit. */
public sealed interface RewardPolicy permits RewardPolicy.Fixed,RewardPolicy.Proportional {
    int pointsScale();

    record Fixed(long units,int pointsScale) implements RewardPolicy {
        public Fixed {
            if (units <= 0 || !validScale(pointsScale)) {
                throw new CampaignException("INVALID_REWARD_POLICY");
            }
        }
    }

    record Proportional(String currency,int paymentScale,int pointsScale,long numerator,long denominator,
                        long minimumPaidUnits,Long maximumRewardUnits) implements RewardPolicy {
        public Proportional {
            if (currency == null || currency.isBlank() || !validScale(paymentScale) || !validScale(pointsScale)
                    || numerator <= 0 || denominator <= 0 || minimumPaidUnits < 0
                    || maximumRewardUnits != null && maximumRewardUnits <= 0) {
                throw new CampaignException("INVALID_REWARD_POLICY");
            }
        }
    }

    private static boolean validScale(int scale) {
        return scale >= 0 && scale <= 18;
    }
}
