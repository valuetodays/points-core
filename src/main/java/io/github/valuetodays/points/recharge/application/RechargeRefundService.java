package io.github.valuetodays.points.recharge.application;

import io.github.valuetodays.points.marketing.domain.BusinessEvent;
import io.github.valuetodays.points.recharge.domain.*;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Accept only trusted external success; never initiate a monetary refund or revoke points. */
public final class RechargeRefundService {
    private final RechargeRepository repository;
    private final Clock clock;
    private final Predicate<String> trustedSource;
    private final Consumer<BusinessEvent.FactIdentity> marketingFence;

    public RechargeRefundService(RechargeRepository repository,Clock clock,Predicate<String> trustedSource,
                                 Consumer<BusinessEvent.FactIdentity> marketingFence) {
        this.repository=Objects.requireNonNull(repository);
        this.clock=Objects.requireNonNull(clock);
        this.trustedSource=Objects.requireNonNull(trustedSource);
        this.marketingFence=Objects.requireNonNull(marketingFence);
    }

    public RefundReceipt refund(String refundId) {
        return repository.read(tx->tx.refundById(refundId)
                .orElseThrow(()->new RechargeException("REFUND_NOT_FOUND")));
    }

    public RefundReceipt confirm(String source,String messageId,RefundFact fact) {
        if (source==null || source.isBlank() || messageId==null || messageId.isBlank()) {
            throw new RechargeException("INVALID_IDENTITY");
        }
        if (!trustedSource.test(source)) {
            throw new RechargeException("REFUND_FORBIDDEN");
        }
        Objects.requireNonNull(fact);
        var accepted=repository.write(tx->{
            var byMessage=tx.refundByMessage(source,messageId);
            if (byMessage.isPresent()) {
                return same(byMessage.orElseThrow(),fact);
            }
            var byId=tx.refundById(fact.refundId());
            if (byId.isPresent()) {
                var previous=same(byId.orElseThrow(),fact);
                tx.insertRefundMessage(source,messageId,fact.refundId());
                return previous;
            }
            var payment=tx.paymentById(fact.paymentId()).orElse(null);
            var receipt=new RefundReceipt(fact,classify(tx,payment,fact),
                    clock.instant().truncatedTo(ChronoUnit.MICROS));
            tx.insertRefund(receipt);
            tx.insertRefundMessage(source,messageId,fact.refundId());
            return receipt;
        });
        return accepted.outcome()==RefundReceipt.Outcome.MATCHED?resumeFence(fact.refundId()):accepted;
    }

    /** Retry only the durable matched fact; never execute money or point operations. */
    public RefundReceipt resumeFence(String refundId) {
        var receipt=repository.read(tx->RechargePurchaseReversal.matched(tx,refundId));
        marketingFence.accept(new BusinessEvent.FactIdentity(RechargeMarketingBridge.SCHEMA.factDomain(),receipt.fact().paymentId()));
        repository.write(tx->{
            RechargePurchaseReversal.matched(tx,refundId);
            if (!tx.refundFenceAcknowledged(refundId)) {
                tx.acknowledgeRefundFence(refundId);
            }
            return null;
        });
        return receipt;
    }

    static RefundReceipt.Outcome classify(RechargeRepository.Session tx,PaymentReceipt payment,RefundFact refund) {
        if (payment==null) {
            return RefundReceipt.Outcome.WAITING_PAYMENT;
        }
        if (payment.outcome()!=PaymentReceipt.Outcome.ACCEPTED) {
            return RefundReceipt.Outcome.ORIGINAL_PAYMENT_NOT_ACCEPTED;
        }
        if (!payment.fact().amount().equals(refund.amount())) {
            return RefundReceipt.Outcome.AMOUNT_MISMATCH;
        }
        if (refund.occurredAt().isBefore(payment.fact().occurredAt())) {
            return RefundReceipt.Outcome.OUTSIDE_WINDOW;
        }
        if (tx.hasMatchedRefund(refund.paymentId())) {
            return RefundReceipt.Outcome.SECOND_REFUND;
        }
        return RefundReceipt.Outcome.MATCHED;
    }

    static void resolveEarly(RechargeRepository.Session tx,PaymentReceipt payment) {
        // No positive marketing fact could have been accepted before this
        // payment existed. The same transaction establishes the refund barrier.
        // The bridge and its trusted authorization reject all later intakes.
        for (var early:tx.waitingRefunds(payment.fact().paymentId())) {
            tx.resolveRefund(early.fact().refundId(),classify(tx,payment,early.fact()));
        }
    }

    private static RefundReceipt same(RefundReceipt receipt,RefundFact fact) {
        if (!receipt.fact().equals(fact)) {
            throw new RechargeException("IDEMPOTENCY_CONFLICT");
        }
        return receipt;
    }
}
