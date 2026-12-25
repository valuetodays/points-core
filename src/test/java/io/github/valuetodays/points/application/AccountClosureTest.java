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

class AccountClosureTest {
    @TempDir Path dir;
    static final Instant T=Instant.parse("2026-12-25T00:00:00Z");
    static final Instant E=T.plusSeconds(60);
    static final SourceRef S=new SourceRef("external","case","case-1");
    static final OwnerRef O=new OwnerRef("person","x");
    Path db(){ return dir.resolve("points.db"); }
    AccountService a(Instant t){ return new AccountService(new SqliteGrantStore(db()),Clock.fixed(t,ZoneOffset.UTC)); }
    GrantService g(Instant t){ return new GrantService(new SqliteGrantStore(db()),Clock.fixed(t,ZoneOffset.UTC)); }
    LedgerService l(Instant t){ return new LedgerService(new SqliteGrantStore(db()),Clock.fixed(t,ZoneOffset.UTC)); }
    Quantity q(long n){ return new Quantity(n,0); }
    AccountLifecycle.Open opening(String key,String account){ return new AccountLifecycle.Open("external",key,account,O,0,S); }
    AccountLifecycle.Transition change(String key,AccountAction action,long revision){
        return new AccountLifecycle.Transition("external",key,"a",action,revision,S,"business instruction");
    }
    void provision(){ a(T).open(opening("open","a")); }
    void error(String code,Runnable run){ assertEquals(code,assertThrows(DomainException.class,run::run).code()); }
    GrantRequest grant(String key,long units,Instant to){
        return new GrantRequest("external",key,"a",List.of(new GrantItem("gift",S,q(units),new ValidityIntent(null,to))));
    }
    ConsumptionRequest consume(String key,long units){ return new ConsumptionRequest("external",key,"a",q(units),null,S); }
    Reservation.Freeze freeze(String key,long units){ return new Reservation.Freeze("external",key,"a",q(units),null,S,null); }
    Reservation.Action act(String key,String id,long units,Reservation.Mode mode){
        return new Reservation.Action("external",key,"a",id,q(units),S,mode);
    }
    Correction.Refund refund(String key,Correction.OriginalKind kind,String id,long units){
        return new Correction.Refund("external",key,"a",kind,id,q(units),S);
    }

    AccountLifecycle.Transition close(){ return change("close",AccountAction.CLOSE,0); }
    AccountLifecycle.CloseRejected blocked(Instant t){
        var rejected=assertThrows(AccountLifecycle.CloseRejected.class,()->a(t).transition(close()));
        assertEquals("ACCOUNT_CLOSE_BLOCKED",rejected.code());
        assertTrue(a(t).findTransition("external","close").isEmpty());
        assertTrue(a(t).history("a").isEmpty());
        assertEquals(AccountStatus.ACTIVE,a(t).account("a").account().status());
        return rejected;
    }

    @Test void emptyAccountClosesPermanentlyWithoutFinancialTransaction(){
        provision();
        var r=a(T).transition(close());
        assertEquals(AccountStatus.CLOSED,r.after());
        assertEquals(1,r.revision());
        assertEquals(r,a(E).transition(close()));
        assertEquals(List.of(r),a(E).history("a"));
        assertEquals(AccountStatus.CLOSED,a(E).account("a").account().status());
        assertEquals(AccountStatus.ACTIVE,a(E).open(opening("open","a")).account().account().status());
        error("ACCOUNT_ALREADY_EXISTS",()->a(E).open(opening("new-open","a")));
        error("INVALID_ACCOUNT_TRANSITION",()->a(E).transition(change("restore",AccountAction.RESTORE,1)));
        error("INVALID_ACCOUNT_TRANSITION",()->a(E).transition(change("new-close",AccountAction.CLOSE,1)));
        assertTrue(l(E).page(new Ledger.Filter("a")).transactions().isEmpty());
        assertEquals(Ledger.Status.PASS,l(E).audit("a").status());
    }

    @Test void restrictedEmptyAccountCanClose(){
        provision();
        var r=a(T).transition(change("restrict",AccountAction.RESTRICT,0));
        var c=a(E).transition(change("close",AccountAction.CLOSE,1));
        assertEquals(AccountStatus.RESTRICTED,c.before());
        assertEquals(AccountStatus.CLOSED,c.after());
        assertEquals(List.of(r,c),a(E).history("a"));
    }

    @Test void availablePendingAndFrozenEachBlockClosure(){
        provision();
        g(T).grant(grant("grant",20,E));
        assertEquals(AccountLifecycle.CloseReason.AVAILABLE,blocked(T).blockers().getFirst().reason());
        var f=g(T).freeze(freeze("freeze",20));
        assertEquals(AccountLifecycle.CloseReason.FROZEN,blocked(E).blockers().getFirst().reason());
        g(E).act(act("release",f.id(),20,Reservation.Mode.RELEASE));
        g(E).grant(new GrantRequest("external","pending","a",List.of(new GrantItem("gift",S,q(10),new ValidityIntent(E.plusSeconds(10),null)))));
        assertEquals(AccountLifecycle.CloseReason.PENDING,blocked(E).blockers().getFirst().reason());
        assertEquals(q(10),g(E).snapshot("a").pending());
    }

    @Test void expirationMustBeExplicitlyRegisteredBeforeClosing(){
        provision();
        var req=grant("grant",20,E);
        var gr=g(T).grant(req);
        var blocker=blocked(E).blockers().getFirst();
        assertEquals(AccountLifecycle.CloseReason.UNREGISTERED_EXPIRATION,blocker.reason());
        assertEquals(gr.batches().getFirst().id(),blocker.batchId());
        assertEquals(q(20),blocker.quantity());
        assertEquals(1,l(E).page(new Ledger.Filter("a")).transactions().size());
        var scan=new ExpirationRequest("external","scan","a");
        var er=g(E).expire(scan);
        a(E).transition(close());
        assertEquals(er,g(E).expire(scan));
        assertEquals(gr,g(E).grant(req));
        error("ACCOUNT_CLOSED",()->g(E).expire(new ExpirationRequest("external","new-scan","a")));
        error("ACCOUNT_CLOSED",()->g(E).grant(grant("new-grant",1,null)));
        error("ACCOUNT_CLOSED",()->g(E).consume(consume("new-consume",1)));
        error("ACCOUNT_CLOSED",()->g(E).freeze(freeze("new-freeze",1)));
        assertEquals(2,l(E).page(new Ledger.Filter("a")).transactions().size());
    }

    @Test void expiredConsumptionStillBlocksUntilEveryRefundIsComplete(){
        provision();
        g(T).grant(grant("grant",100,E));
        var req=consume("consume",100);
        var c=g(T).consume(req);
        var blocker=blocked(E).blockers().getFirst();
        assertEquals(AccountLifecycle.CloseReason.REFUNDABLE,blocker.reason());
        assertEquals(new Ledger.Ref(Ledger.Type.CONSUME,c.id()),blocker.transaction());
        assertEquals(q(100),blocker.quantity());
        var part=refund("part",Correction.OriginalKind.CONSUMPTION,c.id(),40);
        var p=g(E).refund(part);
        assertEquals(q(60),blocked(E).blockers().getFirst().quantity());
        var full=refund("rest",Correction.OriginalKind.CONSUMPTION,c.id(),60);
        var r=g(E).refund(full);
        a(E).transition(close());
        assertEquals(c,g(E).consume(req));
        assertEquals(p,g(E).refund(part));
        assertEquals(r,g(E).refund(full));
        error("ACCOUNT_CLOSED",()->g(E).refund(refund("new",Correction.OriginalKind.CONSUMPTION,c.id(),1)));
        assertEquals(q(100),g(E).snapshot("a").assets().getFirst().registeredExpired());
        assertEquals(Ledger.Status.PASS,l(E).audit("a").status());
    }

    @Test void settlementResponsibilityIsPerOriginalAndZeroSettlementDoesNotBlock(){
        provision();
        g(T).grant(grant("grant",100,E));
        var f=g(T).freeze(freeze("freeze",100));
        var s=g(T).act(act("part",f.id(),60,Reservation.Mode.PARTIAL));
        var fin=act("final",f.id(),0,Reservation.Mode.FINAL);
        var z=g(T).act(fin);
        g(E).expire(new ExpirationRequest("external","scan","a"));
        var blocker=blocked(E).blockers().getFirst();
        assertEquals(new Ledger.Ref(Ledger.Type.SETTLE,s.id()),blocker.transaction());
        assertEquals(q(60),blocker.quantity());
        g(E).refund(refund("refund",Correction.OriginalKind.SETTLEMENT,s.id(),60));
        a(E).transition(close());
        assertEquals(z,g(E).act(fin));
        error("ACCOUNT_CLOSED",()->g(E).act(act("new",f.id(),0,Reservation.Mode.FINAL)));
        assertEquals(Ledger.Status.PASS,l(E).audit("a").status());
    }

    @Test void historicalVolumeMayExceedLongWithoutPreventingSafeClosure(){
        provision();
        var gr=g(T).grant(grant("grant",Long.MAX_VALUE,null));
        for(int i=0;i<3;i++){
            var c=g(T).consume(consume("c"+i,Long.MAX_VALUE));
            g(T).refund(refund("r"+i,Correction.OriginalKind.CONSUMPTION,c.id(),Long.MAX_VALUE));
        }
        var req=new Correction.Revoke("external","revoke","a",gr.id(),List.of(new ConsumptionAllocation(gr.batches().getFirst().id(),q(Long.MAX_VALUE))),S);
        var r=g(T).revoke(req);
        a(T).transition(close());
        assertEquals(r,g(T).revoke(req));
        error("ACCOUNT_CLOSED",()->g(T).revoke(new Correction.Revoke("external","new","a",gr.id(),List.of(new ConsumptionAllocation(gr.batches().getFirst().id(),q(1))),S)));
        assertEquals(Ledger.Status.PASS,l(T).audit("a").status());
    }

    @Test void closeAndGrantCannotBothSucceed() throws Exception {
        provision();
        var state=a(T); var core=g(T);
        var go=new CountDownLatch(1);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var c=pool.submit(()->{go.await(); return outcome(()->state.transition(close()));});
            var g=pool.submit(()->{go.await(); return outcome(()->core.grant(grant("race",1,null)));});
            go.countDown();
            String first=c.get(20,TimeUnit.SECONDS), second=g.get(20,TimeUnit.SECONDS);
            assertTrue((first.equals("OK") && second.equals("ACCOUNT_CLOSED"))
                    || (first.equals("ACCOUNT_CLOSE_BLOCKED") && second.equals("OK")),first+"/"+second);
            assertEquals(first.equals("OK")?q(0):q(1),core.balance("a"));
            assertEquals(Ledger.Status.PASS,l(T).audit("a").status());
        } finally { pool.shutdownNow(); }
    }

    @Test void closeAndExpiredRefundHaveOnlyLegalSerializedOutcomes() throws Exception {
        provision();
        g(T).grant(grant("grant",10,E));
        var original=g(T).consume(consume("consume",10));
        var state=a(E); var core=g(E);
        var go=new CountDownLatch(1);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var c=pool.submit(()->{go.await();return outcome(()->state.transition(close()));});
            var r=pool.submit(()->{go.await();return outcome(()->core.refund(refund("refund",Correction.OriginalKind.CONSUMPTION,original.id(),10)));});
            go.countDown();
            assertEquals("OK",r.get(20,TimeUnit.SECONDS));
            assertTrue(Set.of("OK","ACCOUNT_CLOSE_BLOCKED").contains(c.get(20,TimeUnit.SECONDS)));
            state.transition(close());
            assertEquals(AccountStatus.CLOSED,state.account("a").account().status());
            assertEquals(Ledger.Status.PASS,l(E).audit("a").status());
        } finally { pool.shutdownNow(); }
    }
    @Test void damagedLedgerCannotBeMistakenForZeroResponsibility() throws Exception {
        provision();
        g(T).grant(grant("grant",10,E));
        var c=g(T).consume(consume("consume",10));
        g(E).refund(refund("refund",Correction.OriginalKind.CONSUMPTION,c.id(),10));
        try(var cn=java.sql.DriverManager.getConnection("jdbc:sqlite:"+db());
            var stmt=cn.prepareStatement("UPDATE consumption_tx SET units=11 WHERE id=?")){
            stmt.setString(1,c.id());
            assertEquals(1,stmt.executeUpdate());
        }
        var rejected=blocked(E);
        assertTrue(rejected.blockers().stream().anyMatch(b->b.reason()==AccountLifecycle.CloseReason.LEDGER_INCONSISTENT
                && new Ledger.Ref(Ledger.Type.CONSUME,c.id()).equals(b.transaction())));
        assertEquals(Ledger.Status.FAIL,l(E).audit("a").status());
    }

    private String outcome(Runnable run){
        try { run.run(); return "OK"; }
        catch(DomainException ex){ return ex.code(); }
    }
}
