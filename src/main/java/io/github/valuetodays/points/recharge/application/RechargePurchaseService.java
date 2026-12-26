package io.github.valuetodays.points.recharge.application;

import io.github.valuetodays.points.application.GrantReceipt;
import io.github.valuetodays.points.application.GrantService;
import io.github.valuetodays.points.recharge.domain.RechargeException;
import java.util.Objects;
import java.util.UUID;

/** Internal fulfillment worker: accepts only a persisted payment identity, never a caller-built grant. */
public final class RechargePurchaseService {
    private final RechargeRepository repository;
    private final GrantService core;

    public RechargePurchaseService(RechargeRepository repository,GrantService core) {
        this.repository=Objects.requireNonNull(repository);
        this.core=Objects.requireNonNull(core);
    }

    public PurchaseWork purchase(String paymentId) {
        return repository.read(tx -> required(tx,paymentId));
    }

    private record Claim(PurchaseWork work,boolean fenced,String attemptId) {}

    // Commit UNKNOWN before crossing the independent core transaction boundary.
    PurchaseWork begin(String paymentId) {
        var claim=claim(paymentId);
        if (claim.fenced()) {
            throw new RechargeException("PAYMENT_REFUNDED");
        }
        return claim.work();
    }

    private Claim claim(String paymentId) {
        return repository.write(tx -> {
            var work=required(tx,paymentId);
            if (tx.hasMatchedRefund(paymentId)) {
                return new Claim(work,true,null);
            }
            if (work.state()==PurchaseWork.State.SUCCEEDED) {
                return new Claim(work,false,null);
            }
            if (work.state()==PurchaseWork.State.PENDING) {
                tx.trackPurchase(paymentId);
                tx.markPurchaseUnknown(paymentId);
                work=required(tx,paymentId);
            }
            // Legacy UNKNOWN without a tracked origin is deliberately not upgraded.
            String attempt=UUID.randomUUID().toString();
            tx.startPurchaseAttempt(paymentId,attempt);
            return new Claim(work,false,attempt);
        });
    }

    public GrantReceipt fulfill(String paymentId) {
        var claim=claim(paymentId);
        GrantReceipt result;
        try {
            result=execute(paymentId,claim);
        } catch (RuntimeException | Error ex) {
            try {
                finish(paymentId,claim);
            } catch (RuntimeException cleanup) {
                ex.addSuppressed(cleanup);
            }
            throw ex;
        }
        finish(paymentId,claim);
        return result;
    }

    private void finish(String paymentId,Claim claim) {
        if (claim.attemptId()!=null) {
            repository.write(tx->{
                tx.endPurchaseAttempt(paymentId,claim.attemptId());
                return null;
            });
        }
    }

    private GrantReceipt execute(String paymentId,Claim claim) {
        var work=claim.work();
        var request=work.request();
        var found=core.findGrant(request.caller(),request.requestId());
        if (work.state()==PurchaseWork.State.SUCCEEDED && found.isEmpty()) {
            throw new RechargeException("PURCHASE_CORE_RECEIPT_NOT_FOUND");
        }
        // A refunded UNKNOWN may have an old in-flight claim. Only a positive
        // receipt resolves it; no new core submission or negative conclusion.
        if (claim.fenced() && found.isEmpty()) {
            throw new RechargeException("PAYMENT_REFUNDED");
        }
        var receipt=found.orElseGet(() -> core.grant(request));
        verify(work,receipt);
        repository.write(tx -> {
            var current=required(tx,paymentId);
            verify(current,receipt);
            if (current.state()!=PurchaseWork.State.SUCCEEDED) {
                tx.completePurchase(paymentId,receipt.id(),receipt.batches().getFirst().id());
            }
            return null;
        });
        return receipt;
    }

    public GrantReceipt recover(String paymentId) {
        return fulfill(paymentId);
    }

    private static PurchaseWork required(RechargeRepository.Session tx,String paymentId) {
        if (paymentId==null || paymentId.isBlank()) {
            throw new RechargeException("INVALID_IDENTITY");
        }
        return tx.purchaseByPayment(paymentId).orElseThrow(() -> new RechargeException("PURCHASE_NOT_FOUND"));
    }

    private static void verify(PurchaseWork work,GrantReceipt receipt) {
        if (!work.request().equals(receipt.request()) || receipt.batches().size()!=1
                || !work.accountId().equals(receipt.batches().getFirst().accountId())
                || (work.state()==PurchaseWork.State.SUCCEEDED
                    && (!work.grantId().equals(receipt.id()) || !work.batchId().equals(receipt.batches().getFirst().id())))) {
            throw new RechargeException("PURCHASE_RECEIPT_MISMATCH");
        }
    }
}
