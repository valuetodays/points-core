package io.github.valuetodays.points.recharge.domain;

import java.time.Instant;

/** An authoritative successful external refund, never a refund instruction. */
public record RefundFact(String refundId,String paymentId,Money amount,Instant occurredAt) {
    public RefundFact {
        if (refundId==null || refundId.isBlank() || paymentId==null || paymentId.isBlank()) {
            throw new RechargeException("INVALID_IDENTITY");
        }
        if (amount==null) {
            throw new RechargeException("INVALID_MONEY");
        }
        if (occurredAt==null || occurredAt.getNano()%1000!=0) {
            throw new RechargeException("INVALID_TIME");
        }
    }
}
