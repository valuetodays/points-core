package io.github.valuetodays.points.referral.domain;

/** Historical matching observation, not a live authorization to receive marketing rewards. */
public record FirstRechargeObservation(String paymentId,Outcome outcome,String registrationId) {
    public enum Outcome {
        WAIT_REGISTRATION, WAIT_INVITER, NO_INVITATION, INVALID_INVITATION,
        BEFORE_REGISTRATION, QUALIFIED, NOT_ACCEPTED, NOT_FIRST, REFUNDED
    }

    public boolean pending() {
        return outcome==Outcome.WAIT_REGISTRATION || outcome==Outcome.WAIT_INVITER;
    }
}
