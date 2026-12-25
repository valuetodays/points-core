package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.infrastructure.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.*;
import java.util.*;
import java.math.BigInteger;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.valuetodays.points.application.Ledger.Type.*;
import static io.github.valuetodays.points.application.Ledger.Status.*;

class LedgerServiceTest {
    @TempDir Path temp;
    static final Instant T=Instant.parse("2026-12-25T00:00:00Z");
    static final Instant E=T.plusSeconds(60);
    static final SourceRef S=new SourceRef("external","job","job-1");
    Path db;
    GrantService setup() {
        db=temp.resolve("points.db");
        var f=new SqliteFoundationStore(db);
        f.insertAccount(new PointsAccount("a",new OwnerRef("external","one"),0));
        f.insertAccount(new PointsAccount("b",new OwnerRef("external","two"),0));
        return grantAt(T);
    }
    GrantService grantAt(Instant t) { return new GrantService(new SqliteGrantStore(db),Clock.fixed(t,ZoneOffset.UTC)); }
    LedgerService at(Instant t) { return new LedgerService(new SqliteGrantStore(db),Clock.fixed(t,ZoneOffset.UTC)); }
    Quantity q(long n) { return new Quantity(n,0); }
    GrantItem item(String label,long n,Instant expires) {
        return new GrantItem("gift",new SourceRef("external","award",label),q(n),new ValidityIntent(null,expires));
    }
    GrantReceipt grant(GrantService s,GrantItem... items) {
        return s.grant(new GrantRequest("c",UUID.randomUUID().toString(),"a",List.of(items)));
    }
    ConsumptionReceipt consume(GrantService s,String key,long n) {
        return s.consume(new ConsumptionRequest("c",key,"a",q(n),null,S));
    }
    void error(String code,Runnable run) {
        assertEquals(code,assertThrows(DomainException.class,run::run).code());
    }
    Correction.Refund refund(String key,String id,long n) {
        return new Correction.Refund("c",key,"a",Correction.OriginalKind.CONSUMPTION,id,q(n),S);
    }

    @Test void unifiedLedgerPreservesAllHeadersAndOriginalEffects() {
        var s=setup();
        var g=grant(s,item("x",100,E),item("y",100,null));
        var c=consume(s,"c",40);
        var f=s.freeze(new Reservation.Freeze("c","f","a",q(80),null,S,null));
        s.act(new Reservation.Action("c","release","a",f.id(),q(10),S,Reservation.Mode.RELEASE));
        var finalReceipt=s.act(new Reservation.Action("c","final","a",f.id(),q(30),S,Reservation.Mode.FINAL));
        s.refund(refund("r",c.id(),10));
        s.revoke(new Correction.Revoke("c","v","a",g.id(),List.of(new ConsumptionAllocation(g.batches().get(1).id(),q(20))),S));
        var later=grantAt(E);
        later.expire(new ExpirationRequest("c","e","a"));
        later.expire(new ExpirationRequest("c","e2","a"));
        var ledger=at(E);
        var page=ledger.page(new Ledger.Filter("a"));
        assertEquals(9,page.transactions().size());
        assertEquals(EnumSet.allOf(Ledger.Type.class),new HashSet<>(page.transactions().stream().map(t->t.ref().type()).toList()));
        assertFalse(page.hasMore());
        var finalTx=ledger.detail("a",new Ledger.Ref(SETTLE,finalReceipt.id())).orElseThrow();
        assertEquals("FINAL",finalTx.mode());
        assertEquals(new Ledger.Ref(FREEZE,f.id()),finalTx.original());
        assertEquals(BigInteger.valueOf(70),finalTx.effectUnits());
        assertEquals(finalReceipt.availableAfter().units(),finalTx.receipt().get("availableAfter"));
        assertTrue(ledger.detail("b",new Ledger.Ref(SETTLE,finalReceipt.id())).isEmpty());
        assertTrue(page.transactions().stream().anyMatch(t->t.ref().type()==EXPIRE && t.details().isEmpty()));
        assertEquals(PASS,ledger.audit("a").status());
    }

    @Test void paginationFilteringAndSameTimestampStableOrder() {
        var s=setup();
        var g=grant(s,item("x",100,null),item("y",30,null));
        consume(s,"d1",20);
        consume(s,"d2",10);
        var l=at(T);
        var f=new Ledger.Filter("a",Set.of(),null,null,null,null,1,null);
        var seen=new ArrayList<Ledger.Ref>();
        for(int i=0;i<3;i++) {
            var page=l.page(f);
            assertEquals(1,page.transactions().size());
            seen.add(page.transactions().getFirst().ref());
            assertEquals(i<2,page.hasMore());
            if(i<2) {
                f=new Ledger.Filter("a",Set.of(),null,null,null,null,1,page.nextCursor());
            }
        }
        assertEquals(3,new HashSet<>(seen).size());
        assertEquals(l.page(new Ledger.Filter("a")).transactions().stream().map(Ledger.Transaction::ref).toList(),seen);
        var source=new Ledger.Filter("a",Set.of(GRANT),"c",g.batches().get(1).source(),T,T.plusNanos(1000),50,null);
        assertEquals(2,l.page(source).transactions().getFirst().details().size());
        assertTrue(l.page(new Ledger.Filter("b")).transactions().isEmpty());
        var cursor=l.page(new Ledger.Filter("a",Set.of(),null,null,null,null,1,null)).nextCursor();
        error("INVALID_LEDGER_CURSOR",()->l.page(new Ledger.Filter("a",Set.of(GRANT),null,null,null,null,1,cursor)));
        error("INVALID_LEDGER_CURSOR",()->l.page(new Ledger.Filter("a",Set.of(),null,null,null,null,1,"bad")));
    }

    @Test void historicalUsesActualEffectsAndLogicalExpiryNotFutureRegistration() {
        var s=setup();
        grant(s,item("x",100,E));
        var c=consume(grantAt(T.plusSeconds(1)),"c",30);
        var f=grantAt(T.plusSeconds(2)).freeze(new Reservation.Freeze("c","f","a",q(40),null,S,null));
        grantAt(E.plusSeconds(1)).act(new Reservation.Action("c","a","a",f.id(),q(10),S,Reservation.Mode.FINAL));
        grantAt(E.plusSeconds(2)).refund(refund("r",c.id(),10));
        grantAt(E.plusSeconds(3)).expire(new ExpirationRequest("c","e","a"));
        var l=at(E.plusSeconds(5));
        assertEquals(q(0),l.historical("a",T.minusNanos(1000)).available());
        assertEquals(q(100),l.historical("a",T).available());
        assertEquals(q(70),l.historical("a",T.plusSeconds(1)).available());
        var atEnd=l.historical("a",E);
        assertEquals(q(40),atEnd.frozen());
        assertEquals(q(30),atEnd.assets().getFirst().expired());
        assertEquals(q(0),atEnd.assets().getFirst().registeredExpired());
        var after=l.historical("a",E.plusSeconds(2));
        assertEquals(q(0),after.frozen());
        assertEquals(q(30),after.assets().getFirst().consumed());
        assertEquals(q(70),after.assets().getFirst().expired());
        assertEquals(q(40),after.assets().getFirst().registeredExpired());
        assertEquals(q(70),l.historical("a",E.plusSeconds(3)).assets().getFirst().registeredExpired());
        error("INVALID_HISTORICAL_TIME",()->l.historical("a",E.plusSeconds(6)));
        error("ACCOUNT_NOT_FOUND",()->l.historical("unknown",T));
    }

    @Test void independentAuditDetectsHeaderMismatchEvenWhenProductionProjectionWorks() throws Exception {
        var s=setup();
        grant(s,item("x",100,null));
        var c=consume(s,"c",20);
        assertEquals(PASS,at(T).audit("a").status());
        try(var cn=DriverManager.getConnection("jdbc:sqlite:"+db);var p=cn.prepareStatement("UPDATE consumption_tx SET units=21 WHERE id=?")) {
            p.setString(1,c.id());
            assertEquals(1,p.executeUpdate());
        }
        assertEquals(q(80),s.balance("a"));
        var audit=at(T).audit("a");
        assertEquals(FAIL,audit.status());
        assertTrue(audit.findings().stream().anyMatch(x->x.code().equals("HEADER_DETAIL_MISMATCH") && new Ledger.Ref(CONSUME,c.id()).equals(x.transaction())));
    }

    @Test void longHistoryUsesExactNetQuantity() {
        var s=setup();
        grant(s,item("x",Long.MAX_VALUE,null));
        for(int i=0;i<3;i++) {
            var c=consume(s,"c"+i,Long.MAX_VALUE);
            s.refund(refund("r"+i,c.id(),Long.MAX_VALUE));
        }
        var l=at(T);
        assertEquals(q(Long.MAX_VALUE),l.historical("a",T).available());
        assertEquals(PASS,l.audit("a").status());
        assertEquals(BigInteger.valueOf(Long.MAX_VALUE).multiply(BigInteger.valueOf(3)),
                l.page(new Ledger.Filter("a",Set.of(CONSUME),null,null,null,null,50,null)).transactions().stream()
                    .map(Ledger.Transaction::effectUnits).reduce(BigInteger.ZERO,BigInteger::add));
    }

    void mutate(String sql,String id) throws Exception {
        try(var cn=DriverManager.getConnection("jdbc:sqlite:"+db);var p=cn.prepareStatement(sql)) {
            p.setString(1,id);
            assertEquals(1,p.executeUpdate());
        }
    }
    void finding(String code) {
        var audit=at(T).audit("a");
        assertEquals(FAIL,audit.status());
        assertTrue(audit.findings().stream().anyMatch(f->f.code().equals(code)),audit.toString());
    }

    @Test void excessiveRefundDetectedEvenWithMatchingHeader() throws Exception {
        var s=setup();
        grant(s,item("x",100,null));
        var c=consume(s,"c",20);
        var r=s.refund(refund("r",c.id(),10));
        mutate("UPDATE refund_entry SET units=21 WHERE tx_id=?",r.id());
        mutate("UPDATE refund_tx SET units=21 WHERE id=?",r.id());
        finding("REFUND_OVER_ORIGINAL");
    }

    @Test void overProcessedReservationDetectedWithMatchingHeader() throws Exception {
        var s=setup();
        grant(s,item("x",100,null));
        var f=s.freeze(new Reservation.Freeze("c","f","a",q(50),null,S,null));
        var a=s.act(new Reservation.Action("c","part","a",f.id(),q(20),S,Reservation.Mode.PARTIAL));
        mutate("UPDATE reservation_effect SET units=51 WHERE action_id=?",a.id());
        finding("RESERVATION_OVER_PROCESSED");
    }

    @Test void accountVisibleOrphanDetected() throws Exception {
        var s=setup();
        grant(s,item("x",100,null));
        var c=consume(s,"c",20);
        mutate("UPDATE consumption_entry SET tx_id='missing' WHERE tx_id=?",c.id());
        finding("DETAIL_RELATION_MISMATCH");
    }

    @Test void readsAtExpiryNeverRegisterExpirationOrAlterReceipt() throws Exception {
        var s=setup();
        var g=grant(s,item("x",100,E));
        var l=at(E);
        assertEquals(q(0),l.historical("a",E).available());
        assertEquals(q(0),l.historical("a",E).assets().getFirst().registeredExpired());
        assertEquals(PASS,l.audit("a").status());
        assertEquals(1,l.page(new Ledger.Filter("a")).transactions().size());
        assertEquals(g.id(),l.detail("a",new Ledger.Ref(GRANT,g.id())).orElseThrow().ref().id());
        try(var cn=DriverManager.getConnection("jdbc:sqlite:"+db);var stmt=cn.createStatement();
            var rs=stmt.executeQuery("SELECT COUNT(*) FROM expiration_scan")) {
            assertTrue(rs.next());
            assertEquals(0,rs.getLong(1));
        }
        assertEquals(PASS,at(E).audit("a").status());
    }

    @Test void microsecondOrderAndUninterpretableFacts() throws Exception {
        var s=setup();
        grant(s,item("x",100,null));
        var c=consume(grantAt(T.plusNanos(1000)),"c",20);
        var l=at(T.plusNanos(1000));
        assertEquals(CONSUME,l.page(new Ledger.Filter("a")).transactions().getFirst().ref().type());
        assertEquals(q(100),l.historical("a",T).available());
        assertEquals(q(80),l.historical("a",T.plusNanos(1000)).available());
        mutate("UPDATE consumption_tx SET occurred_at='not-a-time' WHERE id=?",c.id());
        assertEquals(INCOMPLETE,l.audit("a").status());
    }

    @Test void independentProjectionDifferenceDetectedWithoutChangingFacts() {
        var s=setup();
        grant(s,item("x",100,null));
        var real=new SqliteGrantStore(db);
        var badProjection=new io.github.valuetodays.points.application.port.GrantStore() {
            @Override public <X> X write(java.util.function.Function<Write,X> fn) {
                throw new AssertionError("read-only audit attempted write");
            }
            @Override public <X> X read(java.util.function.Function<Read,X> fn) {
                return real.read(tx->fn.apply((Read)java.lang.reflect.Proxy.newProxyInstance(
                        Read.class.getClassLoader(),new Class<?>[]{Read.class},(proxy,method,args)->{
                            if(method.getName().equals("lifecycleAssets")) {
                                return List.of();
                            }
                            try {
                                return method.invoke(tx,args);
                            } catch(java.lang.reflect.InvocationTargetException e) {
                                throw e.getCause();
                            }
                        })));
            }
        };
        var result=new LedgerService(badProjection,Clock.fixed(T,ZoneOffset.UTC)).audit("a");
        assertEquals(FAIL,result.status());
        assertTrue(result.findings().stream().anyMatch(f->f.code().equals("ACCOUNT_PROJECTION_MISMATCH")));
        assertTrue(result.findings().stream().anyMatch(f->f.code().equals("BATCH_PROJECTION_MISMATCH")));
        assertEquals(PASS,at(T).audit("a").status());
    }

    @Test void crossAccountRevocationFactIsNotSilentlyIgnored() throws Exception {
        var s=setup();
        var a=grant(s,item("x",100,null));
        var b=s.grant(new GrantRequest("c","other","b",List.of(item("y",100,null))));
        var v=s.revoke(new Correction.Revoke("c","v","a",a.id(),List.of(new ConsumptionAllocation(a.batches().getFirst().id(),q(20))),S));
        try(var cn=DriverManager.getConnection("jdbc:sqlite:"+db);var p=cn.prepareStatement("UPDATE revocation_entry SET batch_id=? WHERE tx_id=?")) {
            p.setString(1,b.batches().getFirst().id());
            p.setString(2,v.id());
            assertEquals(1,p.executeUpdate());
        }
        finding("DETAIL_RELATION_MISMATCH");
        assertEquals(FAIL,at(T).audit("b").status());
    }

    @Test void legacyGrantWithoutLifecycleRowAndRawMetadataRemainDistinct() throws Exception {
        var s=setup();
        var g=grant(s,item("legacy",100,null));
        mutate("DELETE FROM grant_validity WHERE batch_id=?",g.batches().getFirst().id());
        var foundation=new SqliteFoundationStore(db);
        foundation.insertOriginalBatch(new AssetBatch("metadata-only","a","gift",S,q(500)));
        var l=at(T);
        assertEquals(1,l.page(new Ledger.Filter("a")).transactions().size());
        assertEquals(q(100),l.historical("a",T).available());
        assertEquals(PASS,l.audit("a").status());
        assertEquals(PASS,at(T).audit("a").status());
    }

    @Test void auditRemainsConsistentWhileWriterCommits() throws Exception {
        var s=setup();
        grant(s,item("x",100,null));
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        var start=new java.util.concurrent.CountDownLatch(1);
        try {
            var writer=pool.submit(()->{
                start.await();
                for(int i=0;i<12;i++) {
                    consume(s,"concurrent-"+i,1);
                }
                return true;
            });
            var reader=pool.submit(()->{
                start.await();
                for(int i=0;i<12;i++) {
                    var result=at(T).audit("a");
                    assertEquals(PASS,result.status(),result.toString());
                }
                return true;
            });
            start.countDown();
            assertTrue(writer.get(30,java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(reader.get(30,java.util.concurrent.TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        assertEquals(q(88),at(T).historical("a",T).available());
    }
}
