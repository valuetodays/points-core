package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.application.Correction;
import io.github.valuetodays.points.domain.Quantity;

/** Outcome of a full original reward revocation, separate from grant status. */
public record RewardRevocationResult(Quantity requested,String receiptId,Correction.Shortfall shortfall) {
    public enum State { REVOKED, WAIT_COORDINATION }
    public State state() {
        return receiptId==null?State.WAIT_COORDINATION:State.REVOKED;
    }
}
