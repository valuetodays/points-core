package io.github.valuetodays.points.recharge.application;

import io.github.valuetodays.points.application.*;
import io.github.valuetodays.points.domain.SourceRef;
import io.github.valuetodays.points.recharge.domain.*;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Correct only the immutable original purchase for an accepted full refund. */
public final class RechargePurchaseReversal {
    private final RechargeRepository repository;
    private final GrantService core;

    public RechargePurchaseReversal(RechargeRepository repository,GrantService core) {
        this.repository=Objects.requireNonNull(repository);
        this.core=Objects.requireNonNull(core);
    }

    private record Observation(RefundReceipt refund,PurchaseWork work,boolean noPossibleSubmit,PurchaseReversal prior) {}

    static RefundReceipt matched(RechargeRepository.Session tx,String refundId) {
        var refund=tx.refundById(refundId).orElseThrow(()->new RechargeException("REFUND_NOT_FOUND"));
        if (refund.outcome()!=RefundReceipt.Outcome.MATCHED || !tx.hasMatchedRefund(refund.fact().paymentId())) {
            throw new RechargeException("REFUND_NOT_MATCHED");
        }
        return refund;
    }

    public Optional<PurchaseReversal> result(String refundId) {
        return repository.read(tx->{
            matched(tx,refundId);
            return tx.purchaseReversal(refundId);
        });
    }

    public PurchaseReversal reverse(String refundId) {
        // The committed matched refund is the durable no-new-claim barrier.
        var observed=repository.read(tx->{
            var refund=matched(tx,refundId);
            var paymentId=refund.fact().paymentId();
            var work=tx.purchaseByPayment(paymentId).orElseThrow(()->new RechargeException("PURCHASE_NOT_FOUND"));
            boolean noPossibleSubmit=work.state()==PurchaseWork.State.PENDING
                    || (tx.purchaseTracked(paymentId) && !tx.purchaseActive(paymentId));
            return new Observation(refund,work,noPossibleSubmit,tx.purchaseReversal(refundId).orElse(null));
        });
        var work=observed.work();
        var request=work.request();
        var found=core.findGrant(request.caller(),request.requestId());
        if (found.isEmpty()) {
            if (work.state()==PurchaseWork.State.SUCCEEDED || (observed.prior()!=null
                    && (observed.prior().state()==PurchaseReversal.State.REVOKED
                    || observed.prior().state()==PurchaseReversal.State.WAIT_COORDINATION))) {
                throw new RechargeException("PURCHASE_CORE_RECEIPT_NOT_FOUND");
            }
            // Empty is evidence only with the committed refund barrier and
            // never-claimed or all tracked synchronous attempts returned.
            return save(new PurchaseReversal(refundId,work.paymentId(),work.points(),
                    observed.noPossibleSubmit()?PurchaseReversal.State.NOT_GRANTED:PurchaseReversal.State.WAIT_EXECUTION,null,null));
        }
        if (work.state()==PurchaseWork.State.PENDING || (observed.prior()!=null
                && observed.prior().state()==PurchaseReversal.State.NOT_GRANTED)) {
            throw new RechargeException("PURCHASE_REVERSAL_CONFLICT");
        }
        // Recovery after matching refund is strictly read-only at core for grants.
        var grant=new RechargePurchaseService(repository,core).recover(work.paymentId());
        var revoke=requestFor(work,grant,refundId);
        var prior=core.findRevocation(revoke.caller(),revoke.requestId());
        if (prior.isEmpty() && observed.prior()!=null && observed.prior().state()==PurchaseReversal.State.REVOKED) {
            throw new RechargeException("PURCHASE_REVOCATION_RECEIPT_NOT_FOUND");
        }
        Correction.RevokeReceipt receipt;
        try {
            receipt=prior.orElseGet(()->core.revoke(revoke));
        } catch (Correction.RevocationRejected rejected) {
            if (rejected.shortfalls().size()!=1) {
                throw new RechargeException("PURCHASE_REVOCATION_MISMATCH");
            }
            var shortage=rejected.shortfalls().getFirst();
            verifyShortfall(work,grant,shortage);
            return save(new PurchaseReversal(refundId,work.paymentId(),work.points(),
                    PurchaseReversal.State.WAIT_COORDINATION,null,shortage));
        }
        verify(revoke,receipt);
        return save(new PurchaseReversal(refundId,work.paymentId(),work.points(),PurchaseReversal.State.REVOKED,receipt.id(),null));
    }

    public static Correction.Revoke requestFor(PurchaseWork work,GrantReceipt grant,String refundId) {
        if (!work.request().equals(grant.request()) || grant.batches().size()!=1
                || !work.points().equals(grant.batches().getFirst().originalQuantity())) {
            throw new RechargeException("PURCHASE_RECEIPT_MISMATCH");
        }
        return new Correction.Revoke(work.request().caller(),"revoke-full:v1:"+work.requestId(),work.accountId(),
                grant.id(),List.of(new ConsumptionAllocation(grant.batches().getFirst().id(),work.points())),
                new SourceRef("recharge","refund",refundId));
    }

    private static void verifyShortfall(PurchaseWork work,GrantReceipt grant,Correction.Shortfall shortage) {
        var batch=grant.batches().getFirst().id();
        var current=shortage.current();
        if (!batch.equals(shortage.batchId()) || !batch.equals(current.batchId()) || !work.points().equals(shortage.requested())) {
            throw new RechargeException("PURCHASE_REVOCATION_MISMATCH");
        }
        var total=current.available().add(current.pending()).add(current.frozen()).add(current.consumed())
                .add(current.expired()).add(current.revoked());
        if (!total.equals(work.points()) || current.remaining().units()>=work.points().units()) {
            throw new RechargeException("PURCHASE_REVOCATION_MISMATCH");
        }
    }

    private static void verify(Correction.Revoke request,Correction.RevokeReceipt receipt) {
        var allocation=request.allocations().getFirst();
        if (!request.equals(receipt.request()) || receipt.effects().size()!=1
                || !allocation.batchId().equals(receipt.effects().getFirst().batchId())
                || !allocation.quantity().equals(receipt.effects().getFirst().quantity())
                || receipt.effects().getFirst().flow()!=Correction.Flow.AVAILABLE_REVOKED) {
            throw new RechargeException("PURCHASE_REVOCATION_MISMATCH");
        }
    }

    private PurchaseReversal save(PurchaseReversal value) {
        return repository.write(tx->{
            matched(tx,value.refundId());
            var prior=tx.purchaseReversal(value.refundId()).orElse(null);
            if (prior!=null && prior.terminal()) {
                if (value.terminal() && !prior.equals(value)) {
                    throw new RechargeException("PURCHASE_REVERSAL_CONFLICT");
                }
                return prior;
            }
            if (prior!=null && prior.state()==PurchaseReversal.State.WAIT_COORDINATION
                    && value.state()==PurchaseReversal.State.WAIT_EXECUTION) {
                return prior;
            }
            tx.savePurchaseReversal(value);
            return value;
        });
    }
}
