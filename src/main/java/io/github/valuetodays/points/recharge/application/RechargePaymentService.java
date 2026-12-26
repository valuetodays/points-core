package io.github.valuetodays.points.recharge.application;

import io.github.valuetodays.points.recharge.domain.*;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.function.Predicate;

/** Internal entry point: source identity must come from a trusted adapter, never a client field. */
public final class RechargePaymentService {
    private final RechargeRepository repository;
    private final Clock clock;
    private final Predicate<String> trustedSource;

    public RechargePaymentService(RechargeRepository repository,Clock clock,Predicate<String> trustedSource) {
        this.repository=Objects.requireNonNull(repository);
        this.clock=Objects.requireNonNull(clock);
        this.trustedSource=Objects.requireNonNull(trustedSource);
    }

    public PaymentReceipt confirm(String source,String messageId,PaymentFact fact) {
        if (source == null || source.isBlank() || messageId == null || messageId.isBlank()) {
            throw new RechargeException("INVALID_IDENTITY");
        }
        if (!trustedSource.test(source)) {
            throw new RechargeException("PAYMENT_FORBIDDEN");
        }
        Objects.requireNonNull(fact);
        return repository.write(tx -> {
            var byMessage=tx.paymentByMessage(source,messageId);
            if (byMessage.isPresent()) {
                return requireSame(byMessage.orElseThrow(),fact);
            }
            var byPayment=tx.paymentById(fact.paymentId());
            if (byPayment.isPresent()) {
                var result=requireSame(byPayment.orElseThrow(),fact);
                tx.insertPaymentMessage(source,messageId,fact.paymentId());
                return result;
            }
            Instant now=clock.instant().truncatedTo(ChronoUnit.MICROS);
            var order=tx.orderById(fact.orderId()).orElse(null);
            var outcome=classify(order,fact);
            boolean first=outcome==PaymentReceipt.Outcome.ACCEPTED && !tx.hasAcceptedPayment(order.beneficiary());
            var receipt=new PaymentReceipt(fact,outcome,now,first);
            tx.insertPayment(receipt);
            if (outcome==PaymentReceipt.Outcome.ACCEPTED) {
                tx.insertPurchase(PurchaseWork.pending(fact.paymentId(),order));
            }
            RechargeRefundService.resolveEarly(tx,receipt);
            tx.insertPaymentMessage(source,messageId,fact.paymentId());
            return receipt;
        });
    }

    private static PaymentReceipt requireSame(PaymentReceipt receipt,PaymentFact fact) {
        if (!receipt.fact().equals(fact)) {
            throw new RechargeException("IDEMPOTENCY_CONFLICT");
        }
        return receipt;
    }

    private static PaymentReceipt.Outcome classify(RechargeOrder order,PaymentFact fact) {
        if (order == null) {
            return PaymentReceipt.Outcome.UNKNOWN_ORDER;
        }
        if (!order.price().equals(fact.amount())) {
            return PaymentReceipt.Outcome.AMOUNT_MISMATCH;
        }
        var at=fact.occurredAt();
        if (at.isBefore(order.createdAt()) || !at.isBefore(order.expiresAt())
                || (order.cancelledAt()!=null && !at.isBefore(order.cancelledAt()))) {
            return PaymentReceipt.Outcome.OUTSIDE_WINDOW;
        }
        if (order.paidAt()!=null) {
            return PaymentReceipt.Outcome.SECOND_PAYMENT;
        }
        return PaymentReceipt.Outcome.ACCEPTED;
    }
}
