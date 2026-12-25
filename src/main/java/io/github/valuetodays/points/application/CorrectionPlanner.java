package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.*;
import java.time.Instant;
import java.util.*;
import static io.github.valuetodays.points.application.Correction.*;

/** Pure plans from original allocation facts and one observed asset state. */
final class CorrectionPlanner {
    record RefundPlan(Quantity restored, List<Effect> effects) {}
    record RevokePlan(Quantity available, Quantity pending, List<Effect> effects) {}

    static RefundPlan refund(Refundable original, Quantity requested, List<AssetView> assets, Instant now) {
        var byId = new HashMap<String,AssetView>();
        for (var a : assets) {
            byId.put(a.batch().id(),a);
        }
        var restored = new Quantity(0,requested.scale());
        long needed = requested.units();
        var effects = new ArrayList<Effect>();
        for (int i=original.allocations().size()-1; i>=0 && needed>0; i--) {
            var allocation=original.allocations().get(i);
            long n=Math.min(needed,allocation.remaining().units());
            if (n==0) {
                continue;
            }
            var asset=Objects.requireNonNull(byId.get(allocation.batchId()),"Original asset missing");
            var quantity=new Quantity(n,requested.scale());
            var state=asset.stateAt(now);
            if (state==AssetState.PENDING) {
                throw new IllegalStateException("Consumed asset cannot be pending at trusted current time");
            }
            var flow=state==AssetState.EXPIRED ? Flow.EXPIRED : Flow.AVAILABLE;
            effects.add(new Effect(allocation.batchId(),quantity,flow));
            if (flow==Flow.AVAILABLE) {
                restored=restored.add(quantity);
            }
            needed-=n;
        }
        if (needed!=0) {
            throw new IllegalStateException("Refundable quantity and allocations disagree");
        }
        return new RefundPlan(restored,List.copyOf(effects));
    }

    static RevocableView revocable(String grantId,List<AssetView> assets,Instant now) {
        var batches=assets.stream().filter(a->a.grantId().equals(grantId))
                .sorted(Comparator.comparingInt(AssetView::grantOrdinal))
                .map(a->new Revocable(a.batch().id(),a.quantityAt(AssetState.AVAILABLE,now),
                        a.quantityAt(AssetState.PENDING,now),a.frozen(),a.consumed(),
                        a.quantityAt(AssetState.EXPIRED,now),a.revoked())).toList();
        return new RevocableView(grantId,now,batches);
    }

    static RevokePlan revoke(Revoke request,RevocableView current,int scale) {
        var byId=new HashMap<String,Revocable>();
        for (var a : current.batches()) {
            byId.put(a.batchId(),a);
        }
        var shortfalls=new ArrayList<Shortfall>();
        for (var x : request.allocations()) {
            if (x.quantity().scale()!=scale) {
                throw new DomainException("UNIT_MISMATCH");
            }
            var a=byId.get(x.batchId());
            if (a==null) {
                throw new DomainException("REVOCATION_BATCH_MISMATCH");
            }
            if (x.quantity().units()>a.remaining().units()) {
                shortfalls.add(new Shortfall(x.batchId(),x.quantity(),a));
            }
        }
        if (!shortfalls.isEmpty()) {
            throw new RevocationRejected(shortfalls);
        }
        var available=new Quantity(0,scale);
        var pending=new Quantity(0,scale);
        var effects=new ArrayList<Effect>();
        for (var x : request.allocations()) {
            var a=byId.get(x.batchId());
            boolean isPending=a.pending().units()>0;
            effects.add(new Effect(x.batchId(),x.quantity(),isPending?Flow.PENDING_REVOKED:Flow.AVAILABLE_REVOKED));
            if (isPending) {
                pending=pending.add(x.quantity());
            } else {
                available=available.add(x.quantity());
            }
        }
        return new RevokePlan(available,pending,List.copyOf(effects));
    }
}
