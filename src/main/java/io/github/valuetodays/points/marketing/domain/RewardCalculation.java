package io.github.valuetodays.points.marketing.domain;

/** Pure reward quantity outcome, not a reservation or a core transaction. */
public record RewardCalculation(Status status,long units,int scale) {
    public enum Status { REWARD, BELOW_MINIMUM, ZERO_REWARD }

    public boolean hasReward() {
        return status == Status.REWARD;
    }
}
