package io.github.valuetodays.points.recharge.domain;

import java.time.Instant;
import java.util.Objects;

/** Immutable first acceptance result, including genuine but unmatched funds. */
public record PaymentReceipt(PaymentFact fact,Outcome outcome,Instant receivedAt,boolean first) {
    public enum Outcome {
        ACCEPTED, UNKNOWN_ORDER, AMOUNT_MISMATCH, OUTSIDE_WINDOW, SECOND_PAYMENT
    }

    public PaymentReceipt {
        Objects.requireNonNull(fact);
        Objects.requireNonNull(outcome);
        if (receivedAt == null || receivedAt.getNano()%1000 != 0 || receivedAt.isBefore(fact.occurredAt())) {
            throw new RechargeException("INVALID_TIME");
        }
        if (first && outcome != Outcome.ACCEPTED) {
            throw new RechargeException("INVALID_FIRST_PAYMENT");
        }
    }
}
