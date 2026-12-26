package io.github.valuetodays.points.recharge.domain;

import java.time.Instant;
import java.util.Objects;

/** Immutable cash fact and first receipt time; matching outcome may resolve once payment arrives. */
public record RefundReceipt(RefundFact fact,Outcome outcome,Instant receivedAt) {
    public enum Outcome { WAITING_PAYMENT, MATCHED, AMOUNT_MISMATCH, ORIGINAL_PAYMENT_NOT_ACCEPTED, OUTSIDE_WINDOW, SECOND_REFUND }

    public RefundReceipt {
        Objects.requireNonNull(fact);
        Objects.requireNonNull(outcome);
        if (receivedAt==null || receivedAt.getNano()%1000!=0 || receivedAt.isBefore(fact.occurredAt())) {
            throw new RechargeException("INVALID_TIME");
        }
    }
}
