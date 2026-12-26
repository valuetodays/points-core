package io.github.valuetodays.points.recharge.application;

import io.github.valuetodays.points.application.Correction;
import io.github.valuetodays.points.domain.Quantity;
import java.util.Objects;

/** Independent point-correction result; never a cash refund outcome. */
public record PurchaseReversal(String refundId,String paymentId,Quantity requested,State state,
                               String receiptId,Correction.Shortfall shortfall) {
    public enum State { WAIT_EXECUTION, NOT_GRANTED, WAIT_COORDINATION, REVOKED }

    public PurchaseReversal {
        Objects.requireNonNull(refundId);
        Objects.requireNonNull(paymentId);
        Objects.requireNonNull(requested);
        Objects.requireNonNull(state);
        if ((state==State.REVOKED)!=(receiptId!=null) || (state==State.WAIT_COORDINATION)!=(shortfall!=null)) {
            throw new IllegalArgumentException("Invalid purchase reversal outcome");
        }
    }

    public Quantity remainingResponsibility() {
        return state==State.NOT_GRANTED || state==State.REVOKED?new Quantity(0,requested.scale()):requested;
    }

    public boolean terminal() {
        return state==State.NOT_GRANTED || state==State.REVOKED;
    }
}
