package io.github.valuetodays.points.marketing.domain;

/** Pure reward quantity outcome, not a reservation or a core transaction. */
public record RewardCalculation(Status status,long units,int scale) {
    public enum Status { REWARD, BELOW_MINIMUM, ZERO_REWARD }

    public RewardCalculation {
        if (status == null || units < 0 || scale < 0 || scale > 18
                || (status == Status.REWARD) != (units > 0)) {
            throw new CampaignException("INVALID_REWARD_CALCULATION");
        }
    }

    public boolean hasReward() {
        return status == Status.REWARD;
    }
}
