package io.github.valuetodays.points.recharge.application;

import io.github.valuetodays.points.application.GrantReceipt;
import io.github.valuetodays.points.application.GrantService;
import io.github.valuetodays.points.recharge.domain.RechargeException;
import java.util.Objects;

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

    // Commit UNKNOWN before crossing the independent core transaction boundary.
    PurchaseWork begin(String paymentId) {
        return repository.write(tx -> {
            var work=required(tx,paymentId);
            if (work.state()==PurchaseWork.State.PENDING) {
                tx.markPurchaseUnknown(paymentId);
                return required(tx,paymentId);
            }
            return work;
        });
    }

    public GrantReceipt fulfill(String paymentId) {
        var work=begin(paymentId);
        var request=work.request();
        var found=core.findGrant(request.caller(),request.requestId());
        if (work.state()==PurchaseWork.State.SUCCEEDED && found.isEmpty()) {
            throw new RechargeException("PURCHASE_CORE_RECEIPT_NOT_FOUND");
        }
        // Empty lookup is not proof of failure; only replay the exact frozen request.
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
