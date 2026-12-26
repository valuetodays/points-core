package io.github.valuetodays.points.recharge.application;

import io.github.valuetodays.points.recharge.domain.RechargeOrder;
import io.github.valuetodays.points.recharge.domain.RechargePackage;
import io.github.valuetodays.points.recharge.domain.PaymentReceipt;
import io.github.valuetodays.points.domain.OwnerRef;
import java.time.Instant;
import java.util.Optional;
import java.util.List;
import io.github.valuetodays.points.recharge.domain.RefundReceipt;
import java.util.function.Function;

/** The entire command, identity lookup, mutation and receipt commit share one transaction. */
public interface RechargeRepository {
    record PackageReceipt(String kind, RechargePackage result) {}

    <T> T write(Function<Session,T> operation);
    <T> T read(Function<Session,T> operation);

    interface Session {
        Optional<RechargePackage> packageById(String id);
        Optional<PackageReceipt> packageOperation(String caller,String request);
        void savePackage(RechargePackage offer);
        void insertPackageOperation(String caller,String request,PackageReceipt receipt,Instant at);
        Optional<RechargeOrder> orderById(String id);
        Optional<RechargeOrder> orderByRequest(String caller,String request);
        void insertOrder(String caller,String request,RechargeOrder order);
        void cancelOrder(RechargeOrder order);
        Optional<PaymentReceipt> paymentById(String paymentId);
        Optional<PaymentReceipt> paymentByMessage(String source,String messageId);
        boolean hasAcceptedPayment(OwnerRef beneficiary);
        void insertPayment(PaymentReceipt receipt);
        void insertPaymentMessage(String source,String messageId,String paymentId);
        Optional<RefundReceipt> refundById(String refundId);
        Optional<RefundReceipt> refundByMessage(String source,String messageId);
        boolean hasMatchedRefund(String paymentId);
        List<RefundReceipt> refundsByPayment(String paymentId);
        boolean refundFenceAcknowledged(String refundId);
        void acknowledgeRefundFence(String refundId);
        List<RefundReceipt> waitingRefunds(String paymentId);
        void insertRefund(RefundReceipt receipt);
        void insertRefundMessage(String source,String messageId,String refundId);
        void resolveRefund(String refundId,RefundReceipt.Outcome outcome);
        Optional<PurchaseWork> purchaseByPayment(String paymentId);
        void insertPurchase(PurchaseWork work);
        void markPurchaseUnknown(String paymentId);
        void completePurchase(String paymentId,String grantId,String batchId);
        void trackPurchase(String paymentId);
        void startPurchaseAttempt(String paymentId,String attemptId);
        void endPurchaseAttempt(String paymentId,String attemptId);
        boolean purchaseTracked(String paymentId);
        boolean purchaseActive(String paymentId);
        Optional<PurchaseReversal> purchaseReversal(String refundId);
        void savePurchaseReversal(PurchaseReversal result);
    }
}
