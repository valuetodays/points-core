package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.infrastructure.*;
import io.github.valuetodays.points.application.port.StorageException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.valuetodays.points.application.Reservation.Mode.*;
import static io.github.valuetodays.points.application.Reservation.EffectKind.*;

class ReservationServiceTest {
    @TempDir Path temp;
    static final Instant T = Instant.parse("2026-12-25T00:00:00Z");
    static final Instant E = T.plusSeconds(60);
    static final SourceRef SOURCE = new SourceRef("external", "job", "job-1");
    Path db;
    GrantService setup() {
        db = temp.resolve("points.db");
        var f = new SqliteFoundationStore(db);
        f.insertAccount(new PointsAccount("a", new OwnerRef("external", "one"), 0));
        f.insertAccount(new PointsAccount("b", new OwnerRef("external", "two"), 0));
        return at(T);
    }
    GrantService at(Instant now) {
        return new GrantService(new SqliteGrantStore(db), Clock.fixed(now, ZoneOffset.UTC));
    }
    GrantItem item(String id, long amount, Instant end) {
        return new GrantItem("gift", new SourceRef("external", "award", id), q(amount), new ValidityIntent(null,end));
    }
    GrantReceipt grant(GrantService s, GrantItem... items) {
        return s.grant(new GrantRequest("c", UUID.randomUUID().toString(), "a", List.of(items)));
    }
    Quantity q(long n) { return new Quantity(n,0); }
    Reservation.Freeze freeze(String key, long n, Instant deadline) {
        return new Reservation.Freeze("c",key,"a",q(n),null,SOURCE,deadline);
    }
    Reservation.Action action(String key, String id, long n, Reservation.Mode mode) {
        return new Reservation.Action("c",key,"a",id,q(n),SOURCE,mode);
    }
    void error(String code, Runnable run) {
        assertEquals(code, assertThrows(DomainException.class, run::run).code());
    }

    @Test void freezeSelectsSamePolicyAndExcludesFrozenFromImmediateDebit() {
        var s=setup();
        var g=grant(s,item("perm",40,null),item("finite",30,E));
        var f=s.freeze(freeze("f",50,null));
        assertEquals(List.of(new ConsumptionAllocation(g.batches().get(1).id(),q(30)),
                new ConsumptionAllocation(g.batches().get(0).id(),q(20))),f.allocations());
        assertEquals(q(20),s.balance("a"));
        assertEquals(q(50),f.frozenAfter());
        error("INSUFFICIENT_BALANCE",()->s.consume(new ConsumptionRequest("c","d","a",q(21),null,SOURCE)));
        assertEquals(q(0),s.consume(new ConsumptionRequest("c","d","a",q(20),null,SOURCE)).balanceAfter());
        assertEquals(q(50),s.findReservation(f.id()).orElseThrow().remaining());
    }

    @Test void settleForwardReleaseReverseAndFinalCloses() {
        var s=setup();
        var g=grant(s,item("finite",30,E),item("perm",70,null));
        var f=s.freeze(freeze("f",80,null));
        var p=s.act(action("p",f.id(),20,PARTIAL));
        assertEquals(List.of(new Reservation.Effect(g.batches().get(0).id(),q(20),SETTLE)),p.effects());
        var r=s.act(action("r",f.id(),15,RELEASE));
        assertEquals(List.of(new Reservation.Effect(g.batches().get(1).id(),q(15),RELEASE_AVAILABLE)),r.effects());
        var z=s.act(action("z",f.id(),15,FINAL));
        assertEquals(List.of(new Reservation.Effect(g.batches().get(0).id(),q(10),SETTLE),
                new Reservation.Effect(g.batches().get(1).id(),q(5),SETTLE),
                new Reservation.Effect(g.batches().get(1).id(),q(30),RELEASE_AVAILABLE)),z.effects());
        assertEquals(q(35),z.settledAfter());
        assertEquals(q(45),z.releasedAfter());
        assertEquals(q(65),s.balance("a"));
        assertTrue(s.findReservation(f.id()).orElseThrow().closed());
        assertEquals(p,at(E).act(action("p",f.id(),20,PARTIAL)));
        error("RESERVATION_CLOSED",()->s.act(action("new",f.id(),1,PARTIAL)));
    }

    @Test void expiryScanAndExpiredReleaseAreSeparateFacts() {
        var s=setup();
        var g=grant(s,item("finite",100,E));
        var f=s.freeze(freeze("f",70,null));
        var later=at(E);
        var scan=later.expire(new ExpirationRequest("c","scan","a"));
        assertEquals(q(30),scan.batches().getFirst().quantity());
        var z=later.act(action("z",f.id(),20,FINAL));
        assertEquals(List.of(new Reservation.Effect(g.batches().getFirst().id(),q(20),SETTLE),
                new Reservation.Effect(g.batches().getFirst().id(),q(50),RELEASE_EXPIRED)),z.effects());
        var a=later.snapshot("a").assets().getFirst();
        assertEquals(q(20),a.consumed());
        assertEquals(q(80),a.expired());
        assertEquals(q(80),a.registeredExpired());
        assertTrue(later.expire(new ExpirationRequest("c","scan2","a")).batches().isEmpty());
        assertEquals(scan,later.expire(new ExpirationRequest("c","scan","a")));
    }

    @Test void releaseBeforeScanAndZeroFinal() {
        var s=setup();
        grant(s,item("finite",100,E));
        var f=s.freeze(freeze("f",60,null));
        var later=at(E);
        var z=later.act(action("z",f.id(),0,FINAL));
        assertEquals(1,z.effects().size());
        assertEquals(RELEASE_EXPIRED,z.effects().getFirst().kind());
        assertEquals(q(40),later.expire(new ExpirationRequest("c","scan","a")).batches().getFirst().quantity());
        assertEquals(q(100),later.snapshot("a").assets().getFirst().registeredExpired());
        assertEquals(q(0),at(T).balance("a"));
    }

    @Test void deadlineIsAdvisoryAndReplayBeatsCurrentTime() {
        var s=setup();
        grant(s,item("x",100,null));
        var request=freeze("f",60,E);
        var f=s.freeze(request);
        assertFalse(s.findReservation(f.id()).orElseThrow().overdueAt(T));
        assertTrue(at(E).findReservation(f.id()).orElseThrow().overdueAt(E));
        assertEquals(f,at(E).freeze(request));
        error("INVALID_RESERVATION_DEADLINE",()->at(E).freeze(freeze("bad",1,E)));
        at(E).act(action("close",f.id(),60,PARTIAL));
        assertFalse(at(E).findReservation(f.id()).orElseThrow().overdueAt(E));
    }

    @Test void identitiesOwnershipAndFailedRequestReuse() {
        var s=setup();
        grant(s,item("x",100,null));
        var f=s.freeze(freeze("same",60,null));
        error("IDEMPOTENCY_CONFLICT",()->s.freeze(freeze("same",61,null)));
        error("RESERVATION_AMOUNT_EXCEEDED",()->s.act(action("same",f.id(),61,PARTIAL)));
        var p=s.act(action("same",f.id(),20,PARTIAL));
        error("IDEMPOTENCY_CONFLICT",()->s.act(action("same",f.id(),20,FINAL)));
        var r=s.act(action("same",f.id(),20,RELEASE));
        assertEquals(q(20),r.remainingAfter());
        error("RESERVATION_OWNER_MISMATCH",()->s.act(new Reservation.Action("other","x","a",f.id(),q(1),SOURCE,PARTIAL)));
        error("RESERVATION_OWNER_MISMATCH",()->s.act(new Reservation.Action("c","x","b",f.id(),q(1),SOURCE,PARTIAL)));
        assertEquals(p,s.act(action("same",f.id(),20,PARTIAL)));
        assertEquals(r,at(E).act(action("same",f.id(),20,RELEASE)));
    }

    @Test void capacityIncludesFrozenAndRepeatCyclesDoNotOverflowHistoricalSum() {
        var s=setup();
        grant(s,item("x",Long.MAX_VALUE,null));
        for (int i=0;i<3;i++) {
            var f=s.freeze(freeze("f"+i,Long.MAX_VALUE,null));
            error("QUANTITY_OVERFLOW",()->grant(s,item("overflow",1,null)));
            s.act(action("r"+i,f.id(),Long.MAX_VALUE,RELEASE));
            assertEquals(q(Long.MAX_VALUE),s.balance("a"));
        }
    }

    @Test void finalRollbackRestoresEverythingAndIdentityIsReusable() throws Exception {
        var s=setup();
        grant(s,item("x",100,null));
        var f=s.freeze(freeze("f",80,null));
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db);var st=c.createStatement()) {
            st.execute("CREATE TRIGGER fail_final BEFORE INSERT ON reservation_effect WHEN NEW.kind='RELEASE_AVAILABLE' BEGIN SELECT RAISE(ABORT,'fault'); END");
        }
        var cmd=action("final",f.id(),30,FINAL);
        assertThrows(StorageException.class,()->s.act(cmd));
        assertEquals(q(80),s.findReservation(f.id()).orElseThrow().remaining());
        assertEquals(q(20),s.balance("a"));
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db);var st=c.createStatement()) {
            st.execute("DROP TRIGGER fail_final");
        }
        assertEquals(q(70),s.act(cmd).availableAfter());
    }

    @Test void concurrentFreezeCannotOverdraw() throws Exception {
        var s=setup();
        grant(s,item("x",100,null));
        var pool=Executors.newFixedThreadPool(2);
        try {
            var gate=new CountDownLatch(1);
            List<Future<Boolean>> futures=new ArrayList<>();
            for (int i=0;i<2;i++) {
                String key="f"+i;
                futures.add(pool.submit(()->{
                    gate.await();
                    try {
                        s.freeze(freeze(key,60,null));
                        return true;
                    } catch (DomainException e) {
                        assertEquals("INSUFFICIENT_BALANCE",e.code());
                        return false;
                    }
                }));
            }
            gate.countDown();
            assertNotEquals(futures.get(0).get(15,TimeUnit.SECONDS),futures.get(1).get(15,TimeUnit.SECONDS));
            assertEquals(q(40),s.balance("a"));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void concurrentFinalAndReleaseCannotBothWin() throws Exception {
        var s=setup();
        grant(s,item("x",100,null));
        var f=s.freeze(freeze("f",80,null));
        var pool=Executors.newFixedThreadPool(2);
        try {
            var gate=new CountDownLatch(1);
            var finalRequest=action("final",f.id(),20,FINAL);
            var releaseRequest=action("release",f.id(),80,RELEASE);
            Callable<Boolean> settle=()->{
                gate.await();
                try {
                    s.act(finalRequest);
                    return true;
                } catch (DomainException e) {
                    assertEquals("RESERVATION_CLOSED",e.code());
                    return false;
                }
            };
            Callable<Boolean> release=()->{
                gate.await();
                try {
                    s.act(releaseRequest);
                    return true;
                } catch (DomainException e) {
                    assertEquals("RESERVATION_CLOSED",e.code());
                    return false;
                }
            };
            var x=pool.submit(settle);
            var y=pool.submit(release);
            gate.countDown();
            boolean settled=x.get(15,TimeUnit.SECONDS);
            assertNotEquals(settled,y.get(15,TimeUnit.SECONDS));
            assertEquals(q(settled?80:100),s.balance("a"));
            assertTrue(s.findReservation(f.id()).orElseThrow().closed());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void concurrentSameIdentityReplaysAndScanReleaseConserve() throws Exception {
        var s=setup();
        grant(s,item("x",100,E));
        var f=s.freeze(freeze("f",80,null));
        var later=at(E);
        var request=action("final",f.id(),30,FINAL);
        var pool=Executors.newFixedThreadPool(3);
        try {
            var gate=new CountDownLatch(1);
            Callable<Reservation.ActionReceipt> call=()->{
                gate.await();
                return later.act(request);
            };
            var x=pool.submit(call);
            var y=pool.submit(call);
            var scan=pool.submit(()->{
                gate.await();
                return later.expire(new ExpirationRequest("c","scan","a"));
            });
            gate.countDown();
            assertEquals(x.get(15,TimeUnit.SECONDS),y.get(15,TimeUnit.SECONDS));
            assertEquals(q(20),scan.get(15,TimeUnit.SECONDS).batches().getFirst().quantity());
            var asset=later.snapshot("a").assets().getFirst();
            assertEquals(q(30),asset.consumed());
            assertEquals(q(70),asset.registeredExpired());
            assertEquals(q(0),asset.frozen());
            assertTrue(later.findReservation(f.id()).orElseThrow().closed());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void secondFreezeAllocationFailureRollsBackHeaderAndAllAllocations() throws Exception {
        var s=setup();
        grant(s,item("x",50,E),item("y",50,null));
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db);var st=c.createStatement()) {
            st.execute("CREATE TRIGGER fail_freeze BEFORE INSERT ON reservation_allocation WHEN NEW.ordinal=1 BEGIN SELECT RAISE(ABORT,'fault'); END");
        }
        var request=freeze("f",80,null);
        assertThrows(StorageException.class,()->s.freeze(request));
        assertTrue(s.findFreeze("c","f").isEmpty());
        assertEquals(q(100),s.balance("a"));
        assertEquals(q(0),s.snapshot("a").frozen());
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db);var st=c.createStatement()) {
            st.execute("DROP TRIGGER fail_freeze");
        }
        assertEquals(q(80),s.freeze(request).frozenAfter());
    }

    @Test void settlementFailureAndLegacyReceiptsRemainCompatible() throws Exception {
        var s=setup();
        var old=grant(s,item("x",50,E),item("y",50,null));
        var consume=new ConsumptionRequest("c","old","a",q(10),null,SOURCE);
        var consumed=s.consume(consume);
        // Drop empty EXP-05 tables to recreate the EXP-04 schema before reopening.
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db);var st=c.createStatement()) {
            st.execute("DROP TABLE reservation_effect");
            st.execute("DROP TABLE reservation_action");
            st.execute("DROP TABLE reservation_allocation");
            st.execute("DROP TABLE reservation");
        }
        s=at(T);
        assertEquals(old,s.findGrant(old.caller(),old.requestId()).orElseThrow());
        assertEquals(consumed,s.consume(consume));
        assertEquals(q(0),s.snapshot("a").frozen());
        var f=s.freeze(freeze("f",80,null));
        var service=s;
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db);var st=c.createStatement()) {
            st.execute("CREATE TRIGGER fail_settle BEFORE INSERT ON reservation_effect WHEN NEW.ordinal=1 BEGIN SELECT RAISE(ABORT,'fault'); END");
        }
        var request=action("settle",f.id(),60,PARTIAL);
        assertThrows(StorageException.class,()->service.act(request));
        assertTrue(s.findReservationAction("SETTLE","c","settle").isEmpty());
        assertEquals(q(80),s.findReservation(f.id()).orElseThrow().remaining());
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db);var st=c.createStatement()) {
            st.execute("DROP TRIGGER fail_settle");
        }
        assertEquals(q(60),s.act(request).settledAfter());
        assertEquals(consumed,at(E).consume(consume));
        assertEquals(old,at(E).findGrant(old.caller(),old.requestId()).orElseThrow());
    }

    @Test void allFreezeAndActionSemanticFieldsParticipateInIdentity() {
        var s=setup();
        grant(s,item("x",100,null));
        var original=freeze("f",40,E);
        var f=s.freeze(original);
        var other=s.freeze(freeze("other",20,null));
        for (var changed : List.of(
                new Reservation.Freeze("c","f","b",q(40),null,SOURCE,E),
                new Reservation.Freeze("c","f","a",q(41),null,SOURCE,E),
                new Reservation.Freeze("c","f","a",q(40),"other",SOURCE,E),
                new Reservation.Freeze("c","f","a",q(40),null,new SourceRef("x","y","z"),E),
                new Reservation.Freeze("c","f","a",q(40),null,SOURCE,E.plusSeconds(1)))) {
            error("IDEMPOTENCY_CONFLICT",()->s.freeze(changed));
        }
        for (var mode : List.of(PARTIAL,RELEASE)) {
            String key=mode.name();
            var request=action(key,f.id(),5,mode);
            var receipt=s.act(request);
            for (var changed : List.of(action(key,f.id(),6,mode),action(key,other.id(),5,mode),
                    new Reservation.Action("c",key,"b",f.id(),q(5),SOURCE,mode),
                    new Reservation.Action("c",key,"a",f.id(),q(5),new SourceRef("x","y","z"),mode))) {
                error("IDEMPOTENCY_CONFLICT",()->s.act(changed));
            }
            assertEquals(receipt,s.act(request));
        }
        assertEquals(q(30),s.findReservation(f.id()).orElseThrow().remaining());
        assertEquals(q(20),s.findReservation(other.id()).orElseThrow().remaining());
    }

    @Test void concurrentFreezeAndImmediateConsumptionShareAvailableCapacity() throws Exception {
        var s=setup();
        grant(s,item("x",100,null));
        var pool=Executors.newFixedThreadPool(2);
        try {
            var gate=new CountDownLatch(1);
            Callable<Boolean> freeze=()->{
                gate.await();
                try {
                    s.freeze(freeze("f",70,null));
                    return true;
                } catch (DomainException e) {
                    assertEquals("INSUFFICIENT_BALANCE",e.code());
                    return false;
                }
            };
            Callable<Boolean> consume=()->{
                gate.await();
                try {
                    s.consume(new ConsumptionRequest("c","c","a",q(60),null,SOURCE));
                    return true;
                } catch (DomainException e) {
                    assertEquals("INSUFFICIENT_BALANCE",e.code());
                    return false;
                }
            };
            var x=pool.submit(freeze);
            var y=pool.submit(consume);
            gate.countDown();
            boolean frozen=x.get(15,TimeUnit.SECONDS);
            assertNotEquals(frozen,y.get(15,TimeUnit.SECONDS));
            assertEquals(q(frozen?30:40),s.balance("a"));
            assertEquals(q(frozen?70:0),s.snapshot("a").frozen());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void failedExpiredFinalDoesNotWriteAnyFactAndQueriesAreReadOnly() throws Exception {
        var s=setup();
        grant(s,item("x",100,E));
        var f=s.freeze(freeze("f",80,E));
        var later=at(E);
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db);var st=c.createStatement()) {
            st.execute("CREATE TRIGGER fail_expired BEFORE INSERT ON reservation_effect WHEN NEW.kind='RELEASE_EXPIRED' BEGIN SELECT RAISE(ABORT,'fault'); END");
        }
        var req=action("final",f.id(),30,FINAL);
        assertThrows(StorageException.class,()->later.act(req));
        assertTrue(later.reservationView(f.id()).orElseThrow().overdue());
        assertEquals(q(80),later.findReservation(f.id()).orElseThrow().remaining());
        assertEquals(q(20),later.snapshot("a").assets().getFirst().expired());
        assertEquals(q(0),later.snapshot("a").assets().getFirst().registeredExpired());
        assertTrue(later.findReservationAction("SETTLE","c","final").isEmpty());
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db);var st=c.createStatement()) {
            for (String table : List.of("reservation_action","reservation_effect","expiration_scan","expiration_entry","consumption_tx")) {
                try (var rows=st.executeQuery("SELECT COUNT(*) FROM "+table)) {
                    assertTrue(rows.next());
                    assertEquals(0,rows.getLong(1),table);
                }
            }
            st.execute("DROP TRIGGER fail_expired");
        }
        assertEquals(q(30),later.act(req).settledAfter());
        assertEquals(q(50),later.snapshot("a").assets().getFirst().registeredExpired());
    }

    @Test void repeatedMultiBatchMultiReservationCyclesRemainWithinCapacity() {
        var s=setup();
        long half=Long.MAX_VALUE/2;
        grant(s,item("x",half,E),item("y",half+1,null));
        for (int i=0;i<3;i++) {
            var f=s.freeze(freeze("f"+i,half+1,null));
            var g=s.freeze(freeze("g"+i,half,null));
            assertEquals(q(Long.MAX_VALUE),s.snapshot("a").frozen());
            assertEquals(q(0),s.balance("a"));
            s.act(action("r"+i,f.id(),half+1,RELEASE));
            s.act(action("s"+i,g.id(),half,RELEASE));
            assertEquals(q(Long.MAX_VALUE),s.balance("a"));
            assertEquals(q(0),s.snapshot("a").frozen());
        }
    }
}
