package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.infrastructure.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.valuetodays.points.application.Correction.OriginalKind.*;
import static io.github.valuetodays.points.application.Correction.Flow.*;

class CorrectionServiceTest {
    @TempDir Path temp;
    static final Instant T = Instant.parse("2026-12-25T00:00:00Z");
    static final Instant E = T.plusSeconds(60);
    static final SourceRef S = new SourceRef("external","job","job-1");
    Path db;
    GrantService setup() {
        db=temp.resolve("points.db");
        var f=new SqliteFoundationStore(db);
        f.insertAccount(new PointsAccount("a",new OwnerRef("external","one"),0));
        f.insertAccount(new PointsAccount("b",new OwnerRef("external","two"),0));
        return at(T);
    }
    GrantService at(Instant t) { return new GrantService(new SqliteGrantStore(db),Clock.fixed(t,ZoneOffset.UTC)); }
    Quantity q(long n) { return new Quantity(n,0); }
    GrantItem item(String label,long n,Instant end) {
        return new GrantItem("gift",new SourceRef("external","award",label),q(n),new ValidityIntent(null,end));
    }
    GrantReceipt grant(GrantService s,GrantItem... items) {
        return s.grant(new GrantRequest("c",UUID.randomUUID().toString(),"a",List.of(items)));
    }
    ConsumptionReceipt consume(GrantService s,String key,long n) {
        return s.consume(new ConsumptionRequest("c",key,"a",q(n),null,S));
    }
    Correction.Refund refund(String key,String original,long n) {
        return new Correction.Refund("c",key,"a",CONSUMPTION,original,q(n),S);
    }
    Correction.Revoke revoke(String key,GrantReceipt g,ConsumptionAllocation... allocations) {
        return new Correction.Revoke("c",key,"a",g.id(),List.of(allocations),S);
    }
    ConsumptionAllocation allocation(GrantReceipt g,int index,long units) {
        return new ConsumptionAllocation(g.batches().get(index).id(),q(units));
    }
    void error(String code,Runnable run) {
        assertEquals(code,assertThrows(DomainException.class,run::run).code());
    }

    @Test void refundReversesOriginalAllocationAndKeepsHistoricalReceipt() {
        var s=setup();
        var g=grant(s,item("finite",40,E),item("perm",60,null));
        var c=consume(s,"consume",80);
        var r=s.refund(refund("r1",c.id(),50));
        assertEquals(List.of(new Correction.Effect(g.batches().get(1).id(),q(40),AVAILABLE),
                new Correction.Effect(g.batches().get(0).id(),q(10),AVAILABLE)),r.effects());
        assertEquals(q(70),r.availableAfter());
        assertEquals(q(30),s.refundable("c","a",CONSUMPTION,c.id()).remaining());
        var r2=s.refund(refund("r2",c.id(),30));
        assertEquals(q(100),r2.availableAfter());
        assertEquals(q(0),r2.refundableAfter());
        assertEquals(r,at(E).refund(refund("r1",c.id(),50)));
        assertEquals(c,at(E).findConsumption("c","consume").orElseThrow());
        error("REFUND_AMOUNT_EXCEEDED",()->s.refund(refund("r3",c.id(),1)));
    }

    @Test void refundExpiredAfterScanAddsOnlyNewExpiredFact() {
        var s=setup();
        var g=grant(s,item("finite",100,E));
        var c=consume(s,"consume",70);
        var later=at(E);
        var scan=later.expire(new ExpirationRequest("c","scan","a"));
        assertEquals(q(30),scan.batches().getFirst().quantity());
        var r=later.refund(refund("r",c.id(),50));
        assertEquals(List.of(new Correction.Effect(g.batches().getFirst().id(),q(50),EXPIRED)),r.effects());
        var a=later.snapshot("a").assets().getFirst();
        assertEquals(q(20),a.consumed());
        assertEquals(q(80),a.registeredExpired());
        assertEquals(q(80),a.expired());
        assertEquals(q(0),later.balance("a"));
        assertTrue(later.expire(new ExpirationRequest("c","again","a")).batches().isEmpty());
        assertEquals(scan,later.findExpiration("c","scan").orElseThrow());
    }

    @Test void finalSettlementOnlyActualConsumeRefundable() {
        var s=setup();
        grant(s,item("x",100,null));
        var f=s.freeze(new Reservation.Freeze("c","f","a",q(80),null,S,null));
        var z=s.act(new Reservation.Action("c","z","a",f.id(),q(25),S,Reservation.Mode.FINAL));
        var request=new Correction.Refund("c","refund","a",SETTLEMENT,z.id(),q(25),S);
        assertEquals(q(100),s.refund(request).availableAfter());
        assertTrue(s.findReservation(f.id()).orElseThrow().closed());
        assertEquals(q(25),s.findReservation(f.id()).orElseThrow().settled());
        error("REFUND_AMOUNT_EXCEEDED",()->s.refund(new Correction.Refund("c","other","a",SETTLEMENT,z.id(),q(1),S)));
        assertEquals(z,s.findReservationAction("SETTLE","c","z").orElseThrow());
    }

    @Test void capacityOverflowAndRetryAfterReleaseCapacity() {
        var s=setup();
        grant(s,item("x",Long.MAX_VALUE,null));
        var c=consume(s,"consume",100);
        grant(s,item("y",100,null));
        var req=refund("r",c.id(),100);
        error("QUANTITY_OVERFLOW",()->s.refund(req));
        assertTrue(s.findRefund("c","r").isEmpty());
        assertEquals(q(100),s.refundable("c","a",CONSUMPTION,c.id()).remaining());
        consume(s,"capacity",100);
        assertEquals(q(Long.MAX_VALUE),s.refund(req).availableAfter());
    }

    @Test void grantRevocationIsScopedAtomicAndNormalized() {
        var s=setup();
        var g=grant(s,item("x",60,E),item("y",40,null));
        grant(s,item("other",100,null));
        var c=consume(s,"c1",30);
        var a=allocation(g,0,31);
        var b=allocation(g,1,10);
        error("REVOCATION_AMOUNT_EXCEEDED",()->s.revoke(revoke("v",g,a,b)));
        assertEquals(q(170),s.balance("a"));
        var corrected=allocation(g,0,30);
        var r=s.revoke(revoke("v",g,corrected,b));
        assertEquals(q(130),r.availableAfter());
        assertEquals(r,at(T).revoke(revoke("v",g,b,corrected)));
        assertEquals(q(0),s.revocable("c","a",g.id()).batches().getFirst().remaining());
        s.refund(refund("r",c.id(),20));
        assertEquals(q(140),s.revoke(revoke("v2",g,allocation(g,0,10))).availableAfter());
        assertEquals(g,s.findGrant(g.caller(),g.requestId()).orElseThrow());
    }

    @Test void pendingAndFrozenRevocationBoundaries() {
        var s=setup();
        var g=grant(s,new GrantItem("gift",S,q(40),new ValidityIntent(E,null)),item("x",60,null));
        s.freeze(new Reservation.Freeze("c","f","a",q(50),null,S,null));
        error("REVOCATION_AMOUNT_EXCEEDED",()->s.revoke(revoke("v",g,allocation(g,1,11))));
        var r=s.revoke(revoke("v",g,allocation(g,0,40),allocation(g,1,10)));
        assertEquals(q(0),r.availableAfter());
        assertEquals(q(0),r.pendingAfter());
        assertEquals(q(50),r.frozenAfter());
        assertEquals(q(0),at(E).balance("a"));
    }

    @Test void refundIdentityAndOwnership() {
        var s=setup();
        grant(s,item("x",100,null));
        var c=consume(s,"c1",60);
        var r=s.refund(refund("r",c.id(),20));
        error("IDEMPOTENCY_CONFLICT",()->s.refund(refund("r",c.id(),21)));
        error("CORRECTION_OWNER_MISMATCH",()->s.refund(new Correction.Refund("other","r2","a",CONSUMPTION,c.id(),q(1),S)));
        error("CORRECTION_OWNER_MISMATCH",()->s.refund(new Correction.Refund("c","r2","b",CONSUMPTION,c.id(),q(1),S)));
        error("REFUND_ORIGINAL_NOT_FOUND",()->s.refund(new Correction.Refund("c","r2","a",SETTLEMENT,c.id(),q(1),S)));
        assertEquals(r,at(T).findRefund("c","r").orElseThrow());
    }

    @Test void historicalSumBeyondLongStillHasExactNetConsumption() {
        var s=setup();
        grant(s,item("x",Long.MAX_VALUE,null));
        for(int n=0;n<3;n++) {
            var c=consume(s,"c"+n,Long.MAX_VALUE);
            assertEquals(q(Long.MAX_VALUE),s.refund(refund("r"+n,c.id(),Long.MAX_VALUE)).availableAfter());
            assertEquals(q(0),s.snapshot("a").assets().getFirst().consumed());
        }
    }
}
