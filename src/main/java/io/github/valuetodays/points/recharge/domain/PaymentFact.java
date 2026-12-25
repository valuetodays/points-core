package io.github.valuetodays.points.recharge.domain;

import java.time.Instant;

/** An authoritative successful payment, not a payment request or client assertion. */
public record PaymentFact(String paymentId,String orderId,Money amount,Instant occurredAt) {
    public PaymentFact {
        if (paymentId == null || paymentId.isBlank() || orderId == null || orderId.isBlank()) {
            throw new RechargeException("INVALID_IDENTITY");
        }
        if (amount == null) {
            throw new RechargeException("INVALID_MONEY");
        }
        if (occurredAt == null || occurredAt.getNano()%1000 != 0) {
            throw new RechargeException("INVALID_TIME");
        }
    }
}
