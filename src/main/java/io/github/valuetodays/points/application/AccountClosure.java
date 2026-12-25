package io.github.valuetodays.points.application;

import io.github.valuetodays.points.application.port.GrantStore;
import io.github.valuetodays.points.domain.*;
import java.math.BigInteger;
import java.time.Instant;
import java.util.*;
import static io.github.valuetodays.points.application.AccountLifecycle.*;

/** A close is a responsibility check, never a quantity-changing operation. */
final class AccountClosure {
    private AccountClosure() {}

    static void verify(GrantStore.Read tx,PointsAccount account,Instant observed) {
        var audit=LedgerService.audit(tx,account,observed);
        if (audit.status()!=Ledger.Status.PASS) {
            var blockers=audit.findings().stream()
                    .map(f->new CloseBlocker(CloseReason.LEDGER_INCONSISTENT,f.transaction(),f.batchId(),null,f.code())).toList();
            if (blockers.isEmpty()) {
                blockers=List.of(new CloseBlocker(CloseReason.LEDGER_INCONSISTENT,null,null,null,audit.status().name()));
            }
            throw new CloseRejected(blockers);
        }
        var blockers=new ArrayList<CloseBlocker>();
        var snapshot=GrantService.summarize(account,tx.lifecycleAssets(account.id()),observed);
        for (var batch:snapshot.assets()) {
            String id=batch.batch().id();
            addBatch(blockers,CloseReason.AVAILABLE,id,batch.available());
            addBatch(blockers,CloseReason.PENDING,id,batch.pending());
            addBatch(blockers,CloseReason.FROZEN,id,batch.frozen());
            addBatch(blockers,CloseReason.UNREGISTERED_EXPIRATION,id,batch.expired().subtract(batch.registeredExpired()));
        }

        // Independently derive one obligation per original, then compare the existing refund contract.
        // Historical volume may exceed a long; no account-wide cumulative quantity is calculated.
        var facts=tx.ledgerFacts(account.id()).transactions();
        var remaining=new LinkedHashMap<Ledger.Ref,BigInteger>();
        for (var t:facts) {
            if (t.ref().type()==Ledger.Type.CONSUME || t.ref().type()==Ledger.Type.SETTLE) {
                var units=t.details().stream()
                        .filter(d->d.effect()==Ledger.Effect.CONSUME || d.effect()==Ledger.Effect.SETTLE)
                        .map(d->BigInteger.valueOf(d.units())).reduce(BigInteger.ZERO,BigInteger::add);
                if (units.signum()>0) {
                    remaining.put(t.ref(),units);
                }
            }
        }
        for (var t:facts) {
            if (t.ref().type()==Ledger.Type.REFUND) {
                remaining.merge(t.original(),t.effectUnits().negate(),BigInteger::add);
            }
        }
        for (var entry:remaining.entrySet()) {
            var ref=entry.getKey();
            var units=entry.getValue();
            var kind=ref.type()==Ledger.Type.CONSUME?Correction.OriginalKind.CONSUMPTION:Correction.OriginalKind.SETTLEMENT;
            var original=tx.refundable(kind,ref.id());
            if (units.signum()<0 || original.isEmpty() || !account.id().equals(original.get().accountId())
                    || !units.equals(BigInteger.valueOf(original.get().remaining().units()))) {
                blockers.add(new CloseBlocker(CloseReason.LEDGER_INCONSISTENT,ref,null,null,"REFUNDABLE_PROJECTION_MISMATCH"));
            } else if (units.signum()>0) {
                blockers.add(new CloseBlocker(CloseReason.REFUNDABLE,ref,null,new Quantity(units.longValueExact(),account.scale()),null));
            }
        }
        if (!blockers.isEmpty()) {
            throw new CloseRejected(blockers);
        }
    }

    private static void addBatch(List<CloseBlocker> blockers,CloseReason reason,String id,Quantity quantity) {
        if (quantity.units()>0) {
            blockers.add(new CloseBlocker(reason,null,id,quantity,null));
        }
    }
}
