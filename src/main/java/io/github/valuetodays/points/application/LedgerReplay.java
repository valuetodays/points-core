package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.*;
import java.math.BigInteger;
import java.time.Instant;
import java.util.*;
import static io.github.valuetodays.points.application.Ledger.*;
import static io.github.valuetodays.points.application.Ledger.Type.*;

/** Independent exact fact aggregation; no dependency on the normal balance projection or deduction planner. */
final class LedgerReplay {
    private static final BigInteger ZERO=BigInteger.ZERO;
    private static final BigInteger MAX=BigInteger.valueOf(Long.MAX_VALUE);
    record Result(AccountSnapshot snapshot,List<Finding> findings) {}
    private record AllocationKey(Ref transaction,String batch) {}
    private static final class Batch {
        final Transaction grant;
        final Detail detail;
        BigInteger consumed=ZERO,frozen=ZERO,registered=ZERO,revoked=ZERO;
        Instant ordinaryAt,releaseAt,refundAt;
        Batch(Transaction grant,Detail detail) { this.grant=grant;this.detail=detail; }
        BigInteger remaining() {
            return n(detail.units()).subtract(consumed).subtract(frozen).subtract(revoked);
        }
        Instant registeredAt() {
            // Preserve legacy snapshot marker convention: scan, then expired release, then expired refund.
            return ordinaryAt!=null?ordinaryAt:releaseAt!=null?releaseAt:refundAt;
        }
    }

    private final PointsAccount account;
    private final List<Finding> findings=new ArrayList<>();
    private final Map<Ref,Transaction> originals=new HashMap<>();
    private final Map<String,Batch> batches=new LinkedHashMap<>();
    private final Map<AllocationKey,BigInteger> committed=new HashMap<>(), settledOrReleased=new HashMap<>(), refunded=new HashMap<>();
    private final Map<Ref,Instant> finalAt=new HashMap<>();
    private final Set<Ref> completedFinals=new HashSet<>();

    private LedgerReplay(PointsAccount account) { this.account=account; }

    static Result replay(PointsAccount account,Facts facts,Instant at,boolean current) {
        return new LedgerReplay(account).run(facts,at,current);
    }

    private Result run(Facts facts,Instant at,boolean current) {
        var prefix=facts.transactions().stream().filter(t->!t.occurredAt().isAfter(at))
                .sorted(Comparator.comparing(Transaction::occurredAt).thenComparing(t->t.ref().type()).thenComparing(t->t.ref().id()))
                .toList();
        for(var t:prefix) {
            if(originals.put(t.ref(),t)!=null) {
                issue("DUPLICATE_TRANSACTION",t,null,"unique transaction",t.ref());
            }
            if(t.occurredAt().getNano()%1000!=0) {
                issue("INVALID_FACT_TIME",t,null,"microsecond precision",t.occurredAt());
            }
            if(t.ref().type()==SETTLE && "FINAL".equals(t.mode())) {
                if(finalAt.putIfAbsent(t.original(),t.occurredAt())!=null) {
                    issue("MULTIPLE_FINALS",t,null,"at most one FINAL",t.original());
                }
            }
            for(var d:t.details()) {
                if(d.effect()==Effect.CONSUME || d.effect()==Effect.SETTLE || d.effect()==Effect.FREEZE) {
                    committed.merge(new AllocationKey(t.ref(),d.batchId()),n(d.units()),BigInteger::add);
                }
            }
        }
        for(var f:facts.findings()) {
            if(current || originals.containsKey(f.transaction())) {
                findings.add(f);
            }
        }
        if(current) {
            for(var t:facts.transactions()) {
                if(t.occurredAt().isAfter(at)) {
                    issue("FACT_AFTER_OBSERVATION",t,null,"record time <= observation",t.occurredAt());
                }
            }
        }
        int i=0;
        while(i<prefix.size()) {
            Instant time=prefix.get(i).occurredAt();
            int j=i;
            // All grants at this instant are made visible before checking other same-instant facts.
            while(j<prefix.size() && prefix.get(j).occurredAt().equals(time)) {
                var t=prefix.get(j++);
                if(t.ref().type()==GRANT) {
                    for(var d:t.details()) {
                        if(d.grant()==null) {
                            issue("MISSING_GRANT_FACT",t,d.batchId(),"grant metadata","missing");
                        } else if(batches.putIfAbsent(d.batchId(),new Batch(t,d))!=null) {
                            issue("DUPLICATE_BATCH",t,d.batchId(),"unique batch",d.batchId());
                        }
                    }
                }
            }
            for(int k=i;k<j;k++) {
                apply(prefix.get(k));
            }
            validateState(time);
            for(int k=i;k<j;k++) {
                var t=prefix.get(k);
                if(t.ref().type()==SETTLE && "FINAL".equals(t.mode()) && t.original()!=null) {
                    var original=originals.get(t.original());
                    if(original!=null) {
                        for(var d:original.details()) {
                            var key=new AllocationKey(original.ref(),d.batchId());
                            var remaining=committed.getOrDefault(key,ZERO).subtract(settledOrReleased.getOrDefault(key,ZERO));
                            if(remaining.signum()!=0) {
                                issue("FINAL_NOT_CLOSED",t,d.batchId(),ZERO,remaining);
                            }
                        }
                    }
                    completedFinals.add(t.original());
                }
            }
            i=j;
        }
        boolean valid=validateState(at);
        AccountSnapshot snapshot=valid?snapshot(at):null;
        return new Result(snapshot,List.copyOf(findings));
    }

    private void apply(Transaction t) {
        if(t.scale()!=account.scale() || !account.id().equals(t.accountId())) {
            issue("HEADER_ACCOUNT_UNIT_MISMATCH",t,null,account.id()+"/"+account.scale(),t.accountId()+"/"+t.scale());
        }
        if(t.caller()==null || t.caller().isBlank() || t.requestId()==null || t.requestId().isBlank()) {
            issue("INVALID_REQUEST_IDENTITY",t,null,"nonblank caller and request identity",t.caller()+"/"+t.requestId());
        }
        if(t.details().isEmpty() && t.ref().type()!=EXPIRE) {
            issue("EMPTY_TRANSACTION",t,null,"at least one effect","empty");
        }
        var original=t.original()==null?null:originals.get(t.original());
        if(t.original()!=null && (original==null || original.occurredAt().isAfter(t.occurredAt())
                || original.scale()!=t.scale() || !original.accountId().equals(t.accountId())
                || !original.caller().equals(t.caller()))) {
            issue("ORIGINAL_RELATION_MISMATCH",t,null,"existing original in same account/caller/unit at or before time",t.original());
        }
        if(original!=null && (t.ref().type()==SETTLE || t.ref().type()==RELEASE || t.ref().type()==REFUND)
                && !Objects.equals(t.policyVersion(),original.policyVersion())) {
            issue("ORIGINAL_POLICY_MISMATCH",t,null,original.policyVersion(),t.policyVersion());
        }
        if(t.ref().type()==FREEZE && t.deadline()!=null && !t.deadline().isAfter(t.occurredAt())) {
            issue("INVALID_RESERVATION_DEADLINE",t,null,"deadline after freeze",t.deadline());
        }
        if((t.ref().type()==SETTLE || t.ref().type()==RELEASE) && t.original()!=null) {
            var end=finalAt.get(t.original());
            if(completedFinals.contains(t.original()) || (end!=null && t.occurredAt().isAfter(end))) {
                issue("ACTION_AFTER_FINAL",t,null,"no later action",t.occurredAt());
            }
            if(original!=null && original.requestedUnits()!=null) {
                var total=n(t.receipt().getOrDefault("settledAfter",-1L)).add(n(t.receipt().getOrDefault("releasedAfter",-1L)))
                        .add(n(t.receipt().getOrDefault("remainingAfter",-1L)));
                if(!total.equals(n(original.requestedUnits()))) {
                    issue("RESERVATION_RECEIPT_MISMATCH",t,null,original.requestedUnits(),total);
                }
            }
        }
        BigInteger requestEffect=ZERO;
        var seen=new HashSet<String>();
        int ordinal=0;
        for(var d:t.details()) {
            if(d.ordinal()!=ordinal++ || !seen.add(d.batchId()+"/"+d.effect())) {
                issue("DETAIL_ORDER_OR_DUPLICATE",t,d.batchId(),"contiguous unique effect",d.ordinal());
            }
            if(d.scale()!=t.scale() || !d.accountId().equals(t.accountId()) || d.units()<=0) {
                issue("DETAIL_ACCOUNT_UNIT_MISMATCH",t,d.batchId(),t.accountId()+"/"+t.scale()+"/positive",d.accountId()+"/"+d.scale()+"/"+d.units());
            }
            if(!allowed(t.ref().type(),d.effect()) || (t.ref().type()==SETTLE && "PARTIAL".equals(t.mode()) && d.effect()!=Effect.SETTLE)) {
                issue("EFFECT_TYPE_MISMATCH",t,d.batchId(),t.ref().type(),d.effect());
            }
            if(t.ref().type()!=SETTLE || d.effect()==Effect.SETTLE) {
                requestEffect=requestEffect.add(n(d.units()));
            }
            var b=batches.get(d.batchId());
            if(b==null || b.grant.occurredAt().isAfter(t.occurredAt())) {
                issue("BATCH_NOT_FOUND_AT_TIME",t,d.batchId(),"issued batch at this time",d.batchId());
                continue;
            }
            if(b.detail.scale()!=d.scale() || !b.detail.accountId().equals(d.accountId())) {
                issue("BATCH_ACCOUNT_UNIT_MISMATCH",t,d.batchId(),b.detail.accountId()+"/"+b.detail.scale(),d.accountId()+"/"+d.scale());
            }
            applyEffect(t,d,b,original);
        }
        if(t.requestedUnits()!=null && !n(t.requestedUnits()).equals(requestEffect)) {
            issue("HEADER_DETAIL_MISMATCH",t,null,t.requestedUnits(),requestEffect);
        }
    }

    private static boolean allowed(Type t,Effect e) {
        return switch(t) {
            case GRANT -> e==Effect.GRANT;
            case CONSUME -> e==Effect.CONSUME;
            case FREEZE -> e==Effect.FREEZE;
            case SETTLE -> e==Effect.SETTLE || e==Effect.RELEASE_AVAILABLE || e==Effect.RELEASE_EXPIRED;
            case RELEASE -> e==Effect.RELEASE_AVAILABLE || e==Effect.RELEASE_EXPIRED;
            case EXPIRE -> e==Effect.REGISTER_EXPIRATION;
            case REFUND -> e==Effect.REFUND_AVAILABLE || e==Effect.REFUND_EXPIRED;
            case REVOKE -> e==Effect.REVOKE_PENDING || e==Effect.REVOKE_AVAILABLE;
        };
    }

    private void applyEffect(Transaction t,Detail d,Batch b,Transaction original) {
        var metadata=b.detail.grant();
        var state=metadata.window().stateAt(t.occurredAt());
        var units=n(d.units());
        switch(d.effect()) {
            case GRANT -> {
                if(metadata.window().effectiveAt().isBefore(t.occurredAt()) ||
                        !metadata.window().intent().resolve(t.occurredAt()).equals(metadata.window())) {
                    issue("GRANT_VALIDITY_MISMATCH",t,d.batchId(),"resolved original validity",metadata.window());
                }
            }
            case CONSUME,FREEZE -> {
                if(state!=AssetState.AVAILABLE || !metadata.scope().matches(t.purpose())) {
                    issue("INELIGIBLE_ORIGINAL_ALLOCATION",t,d.batchId(),"available and scope matched",state);
                }
                if(d.effect()==Effect.CONSUME) {
                    b.consumed=b.consumed.add(units);
                } else {
                    b.frozen=b.frozen.add(units);
                }
            }
            case SETTLE,RELEASE_AVAILABLE,RELEASE_EXPIRED -> {
                if(t.original()==null || t.original().type()!=FREEZE || !Objects.equals(t.original().id(),d.reservationId())) {
                    issue("RESERVATION_RELATION_MISMATCH",t,d.batchId(),t.original(),d.reservationId());
                }
                checkLimit(t,d,settledOrReleased,"RESERVATION_OVER_PROCESSED");
                b.frozen=b.frozen.subtract(units);
                if(d.effect()==Effect.SETTLE) {
                    b.consumed=b.consumed.add(units);
                } else {
                    checkExpiryFlow(t,d,state,d.effect()==Effect.RELEASE_EXPIRED);
                    if(d.effect()==Effect.RELEASE_EXPIRED) {
                        b.registered=b.registered.add(units);
                        b.releaseAt=earliest(b.releaseAt,t.occurredAt());
                    }
                }
            }
            case REGISTER_EXPIRATION -> {
                if(state!=AssetState.EXPIRED || !Objects.equals(d.expiresAt(),metadata.window().intent().expiresAt())) {
                    issue("INVALID_EXPIRATION_FACT",t,d.batchId(),metadata.window().intent().expiresAt(),d.expiresAt());
                }
                b.registered=b.registered.add(units);
                b.ordinaryAt=earliest(b.ordinaryAt,t.occurredAt());
            }
            case REFUND_AVAILABLE,REFUND_EXPIRED -> {
                if(t.original()==null || (t.original().type()!=CONSUME && t.original().type()!=SETTLE)) {
                    issue("REFUND_RELATION_MISMATCH",t,d.batchId(),"consumption or settlement",t.original());
                }
                checkLimit(t,d,refunded,"REFUND_OVER_ORIGINAL");
                b.consumed=b.consumed.subtract(units);
                checkExpiryFlow(t,d,state,d.effect()==Effect.REFUND_EXPIRED);
                if(d.effect()==Effect.REFUND_EXPIRED) {
                    b.registered=b.registered.add(units);
                    b.refundAt=earliest(b.refundAt,t.occurredAt());
                }
            }
            case REVOKE_AVAILABLE,REVOKE_PENDING -> {
                if(original==null || !b.grant.ref().equals(original.ref())) {
                    issue("REVOCATION_BATCH_MISMATCH",t,d.batchId(),b.grant.ref(),t.original());
                }
                var expected=d.effect()==Effect.REVOKE_PENDING?AssetState.PENDING:AssetState.AVAILABLE;
                if(state!=expected) {
                    issue("REVOCATION_STATE_MISMATCH",t,d.batchId(),expected,state);
                }
                b.revoked=b.revoked.add(units);
            }
        }
    }

    private void checkLimit(Transaction t,Detail d,Map<AllocationKey,BigInteger> totals,String code) {
        if(t.original()==null) {
            issue(code,t,d.batchId(),"original allocation","missing");
            return;
        }
        var key=new AllocationKey(t.original(),d.batchId());
        var limit=committed.getOrDefault(key,ZERO);
        var total=totals.merge(key,n(d.units()),BigInteger::add);
        if(total.compareTo(limit)>0) {
            issue(code,t,d.batchId(),limit,total);
        }
    }

    private void checkExpiryFlow(Transaction t,Detail d,AssetState state,boolean expired) {
        var expected=expired?AssetState.EXPIRED:AssetState.AVAILABLE;
        if(state!=expected) {
            issue("EXPIRY_FLOW_MISMATCH",t,d.batchId(),expected,state);
        }
    }

    private boolean validateState(Instant at) {
        boolean valid=true;
        BigInteger capacity=ZERO;
        for(var b:batches.values()) {
            var remaining=b.remaining();
            var state=b.detail.grant().window().stateAt(at);
            var expired=state==AssetState.EXPIRED?remaining:ZERO;
            if(remaining.signum()<0 || b.frozen.signum()<0 || b.consumed.signum()<0 || b.revoked.signum()<0
                    || b.registered.signum()<0 || b.registered.compareTo(expired)>0) {
                var f=new Finding("BATCH_CONSERVATION_MISMATCH",b.grant.ref(),b.detail.batchId(),
                        "nonnegative states; registered <= logical expired",
                        "remaining="+remaining+",frozen="+b.frozen+",consumed="+b.consumed+",registered="+b.registered+",expired="+expired+",revoked="+b.revoked);
                if(!findings.contains(f)) {
                    findings.add(f);
                }
                valid=false;
            }
            capacity=capacity.add(b.frozen).add(state==AssetState.EXPIRED?ZERO:remaining);
        }
        if(capacity.signum()<0 || capacity.compareTo(MAX)>0) {
            var f=new Finding("CAPACITY_MISMATCH",null,null,"0.."+MAX,capacity.toString());
            if(!findings.contains(f)) {
                findings.add(f);
            }
            valid=false;
        }
        return valid;
    }

    private AccountSnapshot snapshot(Instant at) {
        var views=new ArrayList<AssetSnapshot>();
        BigInteger available=ZERO,pending=ZERO,frozen=ZERO;
        var ordered=batches.values().stream().sorted(Comparator.comparing((Batch b)->b.grant.ref().id())
                .thenComparingInt(b->b.detail.ordinal())).toList();
        for(var b:ordered) {
            var metadata=b.detail.grant();
            var state=metadata.window().stateAt(at);
            var remainder=b.remaining();
            var a=state==AssetState.AVAILABLE?remainder:ZERO;
            var p=state==AssetState.PENDING?remainder:ZERO;
            var e=state==AssetState.EXPIRED?remainder:ZERO;
            available=available.add(a);
            pending=pending.add(p);
            frozen=frozen.add(b.frozen);
            views.add(new AssetSnapshot(metadata.batch(),metadata.window(),state,b.registeredAt(),metadata.scope(),
                    q(b.consumed),q(p),q(a),q(e),q(b.registered),q(b.frozen),q(b.revoked)));
        }
        return new AccountSnapshot(account.id(),at,q(available),q(pending),views,q(frozen));
    }
    private Quantity q(BigInteger value) { return new Quantity(value.longValueExact(),account.scale()); }
    private static BigInteger n(long units) { return BigInteger.valueOf(units); }
    private static Instant earliest(Instant left,Instant right) { return left==null || right.isBefore(left)?right:left; }
    private void issue(String code,Transaction t,String batch,Object expected,Object actual) {
        findings.add(new Finding(code,t==null?null:t.ref(),batch,String.valueOf(expected),String.valueOf(actual)));
    }
}
