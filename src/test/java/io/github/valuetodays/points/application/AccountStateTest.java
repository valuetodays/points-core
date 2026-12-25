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

class AccountStateTest {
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

    @Test void stateTransitionsAreOrderedAndOriginalReceiptsSurviveLaterRestore(){
        provision();
        var state=a(T);
        var r=state.transition(change("restrict",AccountAction.RESTRICT,0));
        assertEquals(AccountStatus.ACTIVE,r.before());
        assertEquals(AccountStatus.RESTRICTED,r.after());
        assertEquals(1,r.revision());
        assertEquals(AccountStatus.RESTRICTED,a(T).account("a").account().status());
        var restore=state.transition(change("restore",AccountAction.RESTORE,1));
        assertEquals(AccountStatus.ACTIVE,restore.after());
        assertEquals(2,a(T).account("a").revision());
        assertEquals(List.of(r,restore),a(T).history("a"));
        assertEquals(r,a(E).transition(change("restrict",AccountAction.RESTRICT,0)));
        assertEquals(r,a(E).findTransition("external","restrict").orElseThrow());
        assertEquals(AccountStatus.ACTIVE,a(E).account("a").account().status());
        assertEquals(0,a(E).findOpen("external","open").orElseThrow().account().revision());
        assertTrue(l(E).page(new Ledger.Filter("a")).transactions().isEmpty());
    }

    @Test void staleOrIllegalCommandsDoNotOccupyRequestKey(){
        provision();
        var s=a(T);
        error("INVALID_ACCOUNT_TRANSITION",()->s.transition(change("restore",AccountAction.RESTORE,0)));
        assertTrue(s.findTransition("external","restore").isEmpty());
        s.transition(change("restrict",AccountAction.RESTRICT,0));
        error("ACCOUNT_REVISION_MISMATCH",()->s.transition(change("restore",AccountAction.RESTORE,0)));
        error("INVALID_ACCOUNT_TRANSITION",()->s.transition(change("another-restrict",AccountAction.RESTRICT,1)));
        assertTrue(s.findTransition("external","another-restrict").isEmpty());
        s.transition(change("restore",AccountAction.RESTORE,1));
        assertEquals(2,s.history("a").size());
    }

    @Test void openingAndTransitionsShareIdentityButNotWithPointsCommands(){
        provision();
        var s=a(T);
        error("IDEMPOTENCY_CONFLICT",()->s.transition(change("open",AccountAction.RESTRICT,0)));
        g(T).grant(grant("restrict",10,null));
        var r=s.transition(change("restrict",AccountAction.RESTRICT,0));
        error("IDEMPOTENCY_CONFLICT",()->s.open(opening("restrict","b")));
        error("IDEMPOTENCY_CONFLICT",()->s.transition(new AccountLifecycle.Transition("external","restrict","a",AccountAction.RESTRICT,0,S,"changed")));
        error("IDEMPOTENCY_CONFLICT",()->s.transition(new AccountLifecycle.Transition("external","restrict","a",AccountAction.RESTRICT,0,new SourceRef("external","case","changed"),"business instruction")));
        assertEquals(r,s.findTransition("external","restrict").orElseThrow());
        assertTrue(s.findOpen("external","restrict").isEmpty());
        assertEquals(q(10),g(T).balance("a"));
    }

    @Test void restrictBlocksNewWorkButOldReceiptsAndReadOperationsRemainAvailable(){
        provision();
        var core=g(T);
        var gr=core.grant(grant("grant",100,null));
        var cr=core.consume(consume("consume",20));
        var fr=core.freeze(freeze("freeze",10));
        var before=core.snapshot("a");
        a(T).transition(change("restrict",AccountAction.RESTRICT,0));
        assertEquals(gr,core.grant(grant("grant",100,null)));
        assertEquals(cr,core.consume(consume("consume",20)));
        assertEquals(fr,core.freeze(freeze("freeze",10)));
        error("ACCOUNT_RESTRICTED",()->core.grant(grant("new-grant",1,null)));
        error("ACCOUNT_RESTRICTED",()->core.consume(consume("new-consume",1)));
        error("ACCOUNT_RESTRICTED",()->core.freeze(freeze("new-freeze",1)));
        assertTrue(core.findGrant("external","new-grant").isEmpty());
        assertTrue(core.findConsumption("external","new-consume").isEmpty());
        assertTrue(core.findFreeze("external","new-freeze").isEmpty());
        assertEquals(before,core.snapshot("a"));
        assertEquals(q(70),core.eligibleBalance("a",null).eligible());
        assertEquals(before,l(T).historical("a",T));
        assertEquals(3,l(T).page(new Ledger.Filter("a")).transactions().size());
        assertEquals(Ledger.Status.PASS,l(T).audit("a").status());
        a(T).transition(change("restore",AccountAction.RESTORE,1));
        core.grant(grant("new-grant",1,null));
        core.consume(consume("new-consume",1));
        core.freeze(freeze("new-freeze",1));
        assertEquals(6,l(T).page(new Ledger.Filter("a")).transactions().size());
    }

    @Test void restrictedAccountCanFinishEveryExistingTransactionKind(){
        provision();
        var core=g(T);
        var gr=core.grant(grant("grant",100,null));
        var cr=core.consume(consume("consume",20));
        var f=core.freeze(freeze("freeze",40));
        a(T).transition(change("restrict",AccountAction.RESTRICT,0));
        var settle=core.act(act("part",f.id(),10,Reservation.Mode.PARTIAL));
        core.act(act("release",f.id(),5,Reservation.Mode.RELEASE));
        var fin=core.act(act("final",f.id(),15,Reservation.Mode.FINAL));
        assertEquals(q(0),fin.remainingAfter());
        core.refund(refund("refund-consume",Correction.OriginalKind.CONSUMPTION,cr.id(),20));
        core.refund(refund("refund-settle",Correction.OriginalKind.SETTLEMENT,settle.id(),10));
        core.revoke(new Correction.Revoke("external","revoke","a",gr.id(),List.of(new ConsumptionAllocation(gr.batches().getFirst().id(),q(5))),S));
        core.expire(new ExpirationRequest("external","empty-expire","a"));
        assertEquals(q(80),core.balance("a"));
        assertEquals(Ledger.Status.PASS,l(T).audit("a").status());
        assertEquals(AccountStatus.RESTRICTED,a(T).account("a").account().status());
    }

    @Test void validityContinuesDuringRestrictionAndRefundAfterExpiryDoesNotReviveAsset(){
        provision();
        var core=g(T);
        core.grant(grant("grant",100,E));
        var c=core.consume(consume("consume",20));
        var f=core.freeze(freeze("freeze",40));
        a(T.plusSeconds(1)).transition(change("restrict",AccountAction.RESTRICT,0));
        var later=g(E);
        later.act(act("final",f.id(),10,Reservation.Mode.FINAL));
        later.refund(refund("refund",Correction.OriginalKind.CONSUMPTION,c.id(),20));
        later.expire(new ExpirationRequest("external","expire","a"));
        assertEquals(q(0),later.balance("a"));
        assertEquals(q(90),later.snapshot("a").assets().getFirst().expired());
        assertEquals(q(90),later.snapshot("a").assets().getFirst().registeredExpired());
        assertEquals(Ledger.Status.PASS,l(E).audit("a").status());
        a(E).transition(change("restore",AccountAction.RESTORE,1));
        error("INSUFFICIENT_BALANCE",()->g(E).consume(consume("after",1)));
        assertEquals(q(40),l(E).historical("a",T).available());
    }

    @Test void legacyAccountStatusChangesWithoutFabricatingOpeningTime(){
        new SqliteFoundationStore(db()).insertAccount(new PointsAccount("a",O,0));
        var s=a(T);
        s.transition(change("restrict",AccountAction.RESTRICT,0));
        assertNull(a(E).account("a").openedAt());
        assertEquals(1,a(E).account("a").revision());
        assertEquals(AccountStatus.RESTRICTED,new SqliteFoundationStore(db()).findAccount("a").orElseThrow().status());
        assertEquals(1,a(E).history("a").size());
    }

    @Test void concurrentTransitionsWithSameExpectedRevisionCannotBothCommit() throws Exception{
        provision();
        var x=a(T); var y=a(T);
        var start=new CountDownLatch(1);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var first=pool.submit(()->attempt(x,change("x",AccountAction.RESTRICT,0),start));
            var second=pool.submit(()->attempt(y,change("y",AccountAction.RESTRICT,0),start));
            start.countDown();
            var results=List.of(first.get(20,TimeUnit.SECONDS),second.get(20,TimeUnit.SECONDS));
            assertEquals(1,results.stream().filter("OK"::equals).count());
            assertEquals(1,results.stream().filter("ACCOUNT_REVISION_MISMATCH"::equals).count());
            assertEquals(1,a(T).history("a").size());
        } finally { pool.shutdownNow(); }
    }
    private String attempt(AccountService s,AccountLifecycle.Transition t,CountDownLatch start)throws Exception{
        start.await();
        try { s.transition(t); return "OK"; }
        catch(DomainException ex){ return ex.code(); }
    }

    @Test void damagedHistoryCannotSilentlyReenableRestrictedAccount() throws Exception{
        provision();
        var s=a(T);
        s.transition(change("restrict",AccountAction.RESTRICT,0));
        try(var cn=java.sql.DriverManager.getConnection("jdbc:sqlite:"+db());var stmt=cn.createStatement()){
            assertEquals(1,stmt.executeUpdate("DELETE FROM account_transition WHERE account_id='a'"));
        }
        error("ACCOUNT_STATE_INCONSISTENT",()->s.account("a"));
        error("ACCOUNT_STATE_INCONSISTENT",()->g(T).grant(grant("unsafe",1,null)));
    }

    @Test void transitionProjectionFailureRollsBackHistoryAndAllowsRetry() throws Exception {
        provision();
        var s=a(T);
        var request=change("restrict",AccountAction.RESTRICT,0);
        try(var cn=java.sql.DriverManager.getConnection("jdbc:sqlite:"+db());var stmt=cn.createStatement()){
            stmt.executeUpdate("CREATE TRIGGER reject_state BEFORE INSERT ON account_state BEGIN SELECT RAISE(ABORT,'injected'); END");
        }
        assertThrows(io.github.valuetodays.points.application.port.StorageException.class,()->s.transition(request));
        assertEquals(AccountStatus.ACTIVE,s.account("a").account().status());
        assertEquals(0,s.account("a").revision());
        assertTrue(s.history("a").isEmpty());
        assertTrue(s.findTransition("external","restrict").isEmpty());
        try(var cn=java.sql.DriverManager.getConnection("jdbc:sqlite:"+db());var stmt=cn.createStatement()){
            stmt.executeUpdate("DROP TRIGGER reject_state");
        }
        var receipt=a(E).transition(request);
        assertEquals(E,receipt.occurredAt());
        assertEquals(1,receipt.revision());
        assertEquals(List.of(receipt),a(E).history("a"));
    }

    @Test void competingRestrictionAndConsumptionCommitOnlyLegalSerializedOutcome() throws Exception {
        provision();
        g(T).grant(grant("grant",100,null));
        var state=a(T);
        var core=g(T);
        var pool=Executors.newFixedThreadPool(2);
        var go=new CountDownLatch(1);
        try {
            var restriction=pool.submit(()->attempt(state,change("restrict",AccountAction.RESTRICT,0),go));
            var spending=pool.submit(()->{
                go.await();
                try {
                    core.consume(consume("race",30));
                    return "OK";
                } catch(DomainException ex) {
                    return ex.code();
                }
            });
            go.countDown();
            assertEquals("OK",restriction.get(20,TimeUnit.SECONDS));
            String outcome=spending.get(20,TimeUnit.SECONDS);
            assertTrue(Set.of("OK","ACCOUNT_RESTRICTED").contains(outcome),outcome);
            var prior=core.findConsumption("external","race");
            if (outcome.equals("OK")) {
                assertTrue(prior.isPresent());
                assertEquals(q(70),core.balance("a"));
                assertEquals(prior.orElseThrow(),core.consume(consume("race",30)));
            } else {
                assertTrue(prior.isEmpty());
                assertEquals(q(100),core.balance("a"));
            }
            error("ACCOUNT_RESTRICTED",()->core.consume(consume("new-after-restrict",1)));
            assertEquals(Ledger.Status.PASS,l(T).audit("a").status());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void sameTransitionIdentityConcurrentlyReplaysExactlyOneReceipt() throws Exception {
        provision();
        var x=a(T); var y=a(T.plusSeconds(1));
        var request=change("restrict",AccountAction.RESTRICT,0);
        var pool=Executors.newFixedThreadPool(2);
        var go=new CountDownLatch(1);
        try {
            var first=pool.submit(()->{go.await();return x.transition(request);});
            var second=pool.submit(()->{go.await();return y.transition(request);});
            go.countDown();
            var original=first.get(20,TimeUnit.SECONDS);
            assertEquals(original,second.get(20,TimeUnit.SECONDS));
            assertEquals(List.of(original),x.history("a"));
            assertEquals(1,x.account("a").revision());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void inconsistentProjectedStateRejectsNewOperationsAndNeverReportsActive(){
        provision();
        var s=a(T);
        s.transition(change("restrict",AccountAction.RESTRICT,0));
        try(var cn=java.sql.DriverManager.getConnection("jdbc:sqlite:"+db());var stmt=cn.createStatement()){
            assertEquals(1,stmt.executeUpdate("UPDATE account_state SET status='ACTIVE' WHERE account_id='a'"));
        } catch(java.sql.SQLException ex) {
            throw new AssertionError(ex);
        }
        error("ACCOUNT_STATE_INCONSISTENT",()->s.account("a"));
        error("ACCOUNT_STATE_INCONSISTENT",()->g(T).freeze(freeze("unsafe",1)));
        error("ACCOUNT_STATE_INCONSISTENT",()->s.transition(change("restore",AccountAction.RESTORE,1)));
    }
}
