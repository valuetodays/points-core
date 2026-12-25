package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.infrastructure.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.time.*;
import java.sql.DriverManager;
import io.github.valuetodays.points.application.port.StorageException;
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

    @Test void concurrentDifferentRefundsCannotOverRefundAndSameIdentityReplays() throws Exception {
        var s=setup();
        grant(s,item("x",100,null));
        var c=consume(s,"c1",100);
        var pool=Executors.newFixedThreadPool(3);
        try {
            var gate=new CountDownLatch(1);
            Callable<String> first=()->{
                gate.await();
                try {
                    return s.refund(refund("r1",c.id(),70)).id();
                } catch (DomainException ex) {
                    assertEquals("REFUND_AMOUNT_EXCEEDED",ex.code());
                    return "rejected";
                }
            };
            Callable<String> other=()->{
                gate.await();
                try {
                    return s.refund(refund("r2",c.id(),70)).id();
                } catch (DomainException ex) {
                    assertEquals("REFUND_AMOUNT_EXCEEDED",ex.code());
                    return "rejected";
                }
            };
            var x=pool.submit(first);
            var y=pool.submit(first);
            var z=pool.submit(other);
            gate.countDown();
            String a=x.get(15,TimeUnit.SECONDS);
            assertEquals(a,y.get(15,TimeUnit.SECONDS));
            assertNotEquals(a,z.get(15,TimeUnit.SECONDS));
            assertEquals(q(70),s.balance("a"));
            assertEquals(q(30),s.refundable("c","a",CONSUMPTION,c.id()).remaining());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void concurrentRevocationAndFreezeCannotBothSucceed() throws Exception {
        var s=setup();
        var g=grant(s,item("x",100,null));
        var pool=Executors.newFixedThreadPool(2);
        try {
            var gate=new CountDownLatch(1);
            var x=pool.submit(()->{
                gate.await();
                try {
                    s.revoke(revoke("v",g,allocation(g,0,70)));
                    return true;
                } catch (DomainException e) {
                    assertEquals("REVOCATION_AMOUNT_EXCEEDED",e.code());
                    return false;
                }
            });
            var y=pool.submit(()->{
                gate.await();
                try {
                    s.freeze(new Reservation.Freeze("c","f","a",q(60),null,S,null));
                    return true;
                } catch (DomainException e) {
                    assertEquals("INSUFFICIENT_BALANCE",e.code());
                    return false;
                }
            });
            gate.countDown();
            boolean revoked=x.get(15,TimeUnit.SECONDS);
            assertNotEquals(revoked,y.get(15,TimeUnit.SECONDS));
            var a=s.snapshot("a").assets().getFirst();
            assertEquals(q(revoked?70:0),a.revoked());
            assertEquals(q(revoked?0:60),a.frozen());
            assertEquals(q(revoked?30:40),a.available());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void concurrentExpiredRefundAndScanNeverDoubleRegister() throws Exception {
        var s=setup();
        grant(s,item("x",100,E));
        var c=consume(s,"c1",70);
        var later=at(E);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var gate=new CountDownLatch(1);
            var x=pool.submit(()->{
                gate.await();
                return later.refund(refund("r",c.id(),50));
            });
            var y=pool.submit(()->{
                gate.await();
                return later.expire(new ExpirationRequest("c","e","a"));
            });
            gate.countDown();
            assertEquals(EXPIRED,x.get(15,TimeUnit.SECONDS).effects().getFirst().flow());
            assertEquals(q(30),y.get(15,TimeUnit.SECONDS).batches().getFirst().quantity());
            assertEquals(q(80),later.snapshot("a").assets().getFirst().registeredExpired());
            assertTrue(later.expire(new ExpirationRequest("c","e2","a")).batches().isEmpty());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void expiredRefundSecondEffectFailureRollsBackWholeTransaction() throws Exception {
        var s=setup();
        grant(s,item("x",40,E),item("y",60,null));
        var c=consume(s,"c1",100);
        var later=at(E);
        try(var connection=DriverManager.getConnection("jdbc:sqlite:"+db);var st=connection.createStatement()) {
            st.execute("CREATE TRIGGER fail_refund BEFORE INSERT ON refund_entry WHEN NEW.flow='EXPIRED' BEGIN SELECT RAISE(ABORT,'fault'); END");
        }
        var req=refund("r",c.id(),80);
        assertThrows(StorageException.class,()->later.refund(req));
        assertTrue(later.findRefund("c","r").isEmpty());
        assertEquals(q(100),later.refundable("c","a",CONSUMPTION,c.id()).remaining());
        assertEquals(q(0),later.balance("a"));
        try(var connection=DriverManager.getConnection("jdbc:sqlite:"+db);var st=connection.createStatement()) {
            st.execute("DROP TRIGGER fail_refund");
        }
        assertEquals(q(60),later.refund(req).availableAfter());
        assertEquals(q(20),later.refundable("c","a",CONSUMPTION,c.id()).remaining());
    }

    @Test void secondRevocationEffectFailureRollsBackAndShortfallContainsExactState() throws Exception {
        var s=setup();
        var g=grant(s,item("x",50,E),item("y",50,null));
        var c=consume(s,"c1",20);
        var bad=assertThrows(Correction.RevocationRejected.class,()->s.revoke(revoke("bad",g,allocation(g,0,31),allocation(g,1,51))));
        assertEquals(2,bad.shortfalls().size());
        var shortfall=bad.shortfalls().stream().filter(x->x.batchId().equals(g.batches().getFirst().id())).findFirst().orElseThrow();
        assertEquals(q(30),shortfall.current().remaining());
        assertEquals(q(20),shortfall.current().consumed());
        try(var connection=DriverManager.getConnection("jdbc:sqlite:"+db);var st=connection.createStatement()) {
            st.execute("CREATE TRIGGER fail_revocation BEFORE INSERT ON revocation_entry WHEN NEW.ordinal=1 BEGIN SELECT RAISE(ABORT,'fault'); END");
        }
        var req=revoke("v",g,allocation(g,0,30),allocation(g,1,50));
        assertThrows(StorageException.class,()->s.revoke(req));
        assertEquals(q(80),s.balance("a"));
        assertTrue(s.findRevocation("c","v").isEmpty());
        try(var connection=DriverManager.getConnection("jdbc:sqlite:"+db);var st=connection.createStatement()) {
            st.execute("DROP TRIGGER fail_revocation");
        }
        assertEquals(q(0),s.revoke(req).availableAfter());
        assertEquals(c,s.findConsumption("c","c1").orElseThrow());
    }

    @Test void legacyLedgerReopensWithoutFabricatingCorrectionHistory() throws Exception {
        var s=setup();
        var g=grant(s,item("x",100,null));
        var c=consume(s,"c1",20);
        var f=s.freeze(new Reservation.Freeze("c","f","a",q(60),null,S,null));
        var a=s.act(new Reservation.Action("c","a","a",f.id(),q(30),S,Reservation.Mode.FINAL));
        try(var connection=DriverManager.getConnection("jdbc:sqlite:"+db);var st=connection.createStatement()) {
            st.execute("DROP TABLE refund_entry");
            st.execute("DROP TABLE refund_tx");
            st.execute("DROP TABLE revocation_entry");
            st.execute("DROP TABLE revocation_tx");
        }
        var reopened=at(T);
        assertEquals(g,reopened.findGrant(g.caller(),g.requestId()).orElseThrow());
        assertEquals(c,reopened.findConsumption("c","c1").orElseThrow());
        assertEquals(a,reopened.findReservationAction("SETTLE","c","a").orElseThrow());
        assertEquals(q(0),reopened.snapshot("a").assets().getFirst().revoked());
        assertEquals(q(50),reopened.balance("a"));
        assertEquals(q(70),reopened.refund(refund("r",c.id(),20)).availableAfter());
        assertEquals(q(100),reopened.refund(new Correction.Refund("c","r2","a",SETTLEMENT,a.id(),q(30),S)).availableAfter());
    }

    @Test void capacityIncludesFrozenAndPendingAndExpiredRefundNeedsNoCapacity() {
        var s=setup();
        grant(s,item("x",100,E));
        var c=consume(s,"c1",100);
        grant(s,new GrantItem("gift",S,q(100),new ValidityIntent(E.plusSeconds(1),null)),
                item("perm",Long.MAX_VALUE-100,null));
        s.freeze(new Reservation.Freeze("c","f","a",q(50),null,S,null));
        error("QUANTITY_OVERFLOW",()->s.refund(refund("r",c.id(),1)));
        var r=at(E).refund(refund("r",c.id(),100));
        assertEquals(EXPIRED,r.effects().getFirst().flow());
        assertEquals(q(Long.MAX_VALUE-150),r.availableAfter());
        assertEquals(q(100),r.pendingAfter());
        assertEquals(q(50),r.frozenAfter());
    }

    @Test void repeatSettlementRefundAndConsumeAcrossLongLimit() {
        var s=setup();
        grant(s,item("x",Long.MAX_VALUE,null));
        for (int n=0;n<3;n++) {
            var f=s.freeze(new Reservation.Freeze("c","f"+n,"a",q(Long.MAX_VALUE),null,S,null));
            var a=s.act(new Reservation.Action("c","a"+n,"a",f.id(),q(Long.MAX_VALUE),S,Reservation.Mode.FINAL));
            assertEquals(q(Long.MAX_VALUE),s.refund(new Correction.Refund("c","r"+n,"a",SETTLEMENT,a.id(),q(Long.MAX_VALUE),S)).availableAfter());
            assertEquals(q(Long.MAX_VALUE),s.findReservation(f.id()).orElseThrow().settled());
        }
        assertEquals(q(0),s.snapshot("a").assets().getFirst().consumed());
    }

    @Test void concurrentDifferentOriginalsCompeteForAccountCapacity() throws Exception {
        var s=setup();
        grant(s,item("x",Long.MAX_VALUE,null));
        var a=consume(s,"a",100);
        var b=consume(s,"b",100);
        grant(s,item("y",100,null));
        var pool=Executors.newFixedThreadPool(2);
        try {
            var gate=new CountDownLatch(1);
            var requests=List.of(refund("ra",a.id(),100),refund("rb",b.id(),100));
            var futures=new ArrayList<Future<Boolean>>();
            for (var req : requests) {
                futures.add(pool.submit(()->{
                    gate.await();
                    try {
                        s.refund(req);
                        return true;
                    } catch (DomainException e) {
                        assertEquals("QUANTITY_OVERFLOW",e.code());
                        return false;
                    }
                }));
            }
            gate.countDown();
            assertNotEquals(futures.getFirst().get(15,TimeUnit.SECONDS),futures.getLast().get(15,TimeUnit.SECONDS));
            assertEquals(q(Long.MAX_VALUE),s.balance("a"));
            assertEquals(q(100),s.refundable("c","a",CONSUMPTION,a.id()).remaining()
                    .add(s.refundable("c","a",CONSUMPTION,b.id()).remaining()));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void concurrentRevocationAndDirectConsumptionShareBatchAvailable() throws Exception {
        var s=setup();
        var g=grant(s,item("x",100,null));
        var pool=Executors.newFixedThreadPool(2);
        try {
            var gate=new CountDownLatch(1);
            var x=pool.submit(()->{
                gate.await();
                try {
                    s.revoke(revoke("v",g,allocation(g,0,60)));
                    return true;
                } catch (DomainException e) {
                    assertEquals("REVOCATION_AMOUNT_EXCEEDED",e.code());
                    return false;
                }
            });
            var y=pool.submit(()->{
                gate.await();
                try {
                    consume(s,"d",70);
                    return true;
                } catch (DomainException e) {
                    assertEquals("INSUFFICIENT_BALANCE",e.code());
                    return false;
                }
            });
            gate.countDown();
            boolean revoked=x.get(15,TimeUnit.SECONDS);
            assertNotEquals(revoked,y.get(15,TimeUnit.SECONDS));
            assertEquals(q(revoked?40:30),s.balance("a"));
            var view=s.snapshot("a").assets().getFirst();
            assertEquals(q(revoked?60:0),view.revoked());
            assertEquals(q(revoked?0:70),view.consumed());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void queriesAndRejectedCorrectionsNeverWriteLedger() throws Exception {
        var s=setup();
        var g=grant(s,item("x",100,E));
        var c=consume(s,"c",30);
        var later=at(E);
        assertEquals(q(30),later.refundable("c","a",CONSUMPTION,c.id()).remaining());
        var view=later.revocable("c","a",g.id()).batches().getFirst();
        assertEquals(q(70),view.expired());
        assertEquals(q(0),view.remaining());
        error("REVOCATION_AMOUNT_EXCEEDED",()->later.revoke(revoke("v",g,allocation(g,0,1))));
        error("REFUND_AMOUNT_EXCEEDED",()->later.refund(refund("r",c.id(),31)));
        try(var connection=DriverManager.getConnection("jdbc:sqlite:"+db);var st=connection.createStatement()) {
            for (String table : List.of("refund_tx","refund_entry","revocation_tx","revocation_entry","expiration_scan","expiration_entry")) {
                try(var rows=st.executeQuery("SELECT COUNT(*) FROM "+table)) {
                    assertTrue(rows.next());
                    assertEquals(0,rows.getLong(1),table);
                }
            }
        }
        assertEquals(q(0),later.snapshot("a").assets().getFirst().registeredExpired());
    }

    @Test void invalidRevocationAndChangedOriginalCannotConsumeIdentity() {
        var s=setup();
        var g=grant(s,item("x",100,null));
        var other=grant(s,item("y",100,null));
        error("INVALID_ALLOCATION",()->new ConsumptionAllocation(g.batches().getFirst().id(),q(0)));
        error("UNIT_MISMATCH",()->s.revoke(revoke("v",g,new ConsumptionAllocation(g.batches().getFirst().id(),new Quantity(1,1)))));
        var receipt=s.revoke(revoke("v",g,allocation(g,0,10)));
        error("IDEMPOTENCY_CONFLICT",()->s.revoke(revoke("v",other,allocation(other,0,10))));
        assertEquals(receipt,s.findRevocation("c","v").orElseThrow());
        assertEquals(q(190),s.balance("a"));
    }
}
