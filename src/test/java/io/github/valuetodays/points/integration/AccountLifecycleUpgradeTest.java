package io.github.valuetodays.points.integration;

import io.github.valuetodays.points.application.*;
import io.github.valuetodays.points.application.port.StorageException;
import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.infrastructure.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class AccountLifecycleUpgradeTest {
    @TempDir Path directory;
    static final Instant T=Instant.parse("2026-12-25T00:00:00Z");
    static final Instant E=T.plusSeconds(60);
    static final String CALLER="legacy-service";
    static final SourceRef S=new SourceRef("legacy","fixture","old");
    Path db(){ return directory.resolve("legacy.sqlite"); }
    Quantity q(long n){ return new Quantity(n,0); }
    Clock clock(Instant at){ return Clock.fixed(at,ZoneOffset.UTC); }
    Connection connect() throws SQLException {
        var c=DriverManager.getConnection("jdbc:sqlite:"+db());
        try(var s=c.createStatement()){
            s.execute("PRAGMA foreign_keys=ON");
        }
        return c;
    }
    void legacy() throws Exception {
        try(var in=getClass().getResourceAsStream("/legacy/exp08-ledger.sql");var c=connect();var s=c.createStatement()){
            assertNotNull(in);
            for(String sql:new String(in.readAllBytes(),StandardCharsets.UTF_8).split(";")){
                if(!sql.isBlank()){
                    s.executeUpdate(sql);
                }
            }
        }
    }
    Map<String,String> schema() throws SQLException {
        var result=new TreeMap<String,String>();
        try(var c=connect();var s=c.createStatement();var r=s.executeQuery("SELECT name,sql FROM sqlite_master WHERE sql IS NOT NULL ORDER BY name")){
            while(r.next()){
                result.put(r.getString(1),r.getString(2));
            }
        }
        return result;
    }
    Map<String,List<List<String>>> rows() throws SQLException {
        var result=new TreeMap<String,List<List<String>>>();
        try(var c=connect();var s=c.createStatement();var r=s.executeQuery("SELECT name FROM sqlite_master WHERE type='table' ORDER BY name")){
            while(r.next()){
                String table=r.getString(1);
                var data=new ArrayList<List<String>>();
                try(var reader=c.createStatement();var records=reader.executeQuery("SELECT * FROM "+table+" ORDER BY rowid")){
                    while(records.next()){
                        var row=new ArrayList<String>();
                        for(int i=1;i<=records.getMetaData().getColumnCount();i++){
                            row.add(records.getString(i));
                        }
                        data.add(row);
                    }
                }
                result.put(table,data);
            }
        }
        return result;
    }
    void integrity() throws SQLException {
        try(var c=connect();var s=c.createStatement();var r=s.executeQuery("PRAGMA foreign_key_check")){
            assertFalse(r.next());
        }
        try(var c=connect();var s=c.createStatement();var r=s.executeQuery("PRAGMA integrity_check")){
            assertTrue(r.next());
            assertEquals("ok",r.getString(1));
            assertFalse(r.next());
        }
    }
    AccountLifecycle.Transition change(String key,String id,AccountAction action,long revision){
        return new AccountLifecycle.Transition("external",key,id,action,revision,S,"test");
    }
    void error(String code,Runnable op){
        assertEquals(code,assertThrows(DomainException.class,op::run).code());
    }

    @Test void oldSchemaAndAllEightTransactionTypesSurviveAdditiveUpgrade() throws Exception {
        legacy();
        var oldSchema=schema();
        var oldRows=rows();
        assertFalse(oldSchema.containsKey("account_open"));
        assertFalse(oldSchema.containsKey("account_state"));
        assertFalse(oldSchema.containsKey("account_transition"));
        integrity();
        var store=new SqliteGrantStore(db());
        var upgradedSchema=schema();
        oldSchema.forEach((name,sql)->assertEquals(sql,upgradedSchema.get(name),name));
        var upgradedRows=rows();
        oldRows.forEach((table,data)->assertEquals(data,upgradedRows.get(table),table));
        for(String table:List.of("account_open","account_state","account_transition")){
            assertTrue(upgradedRows.get(table).isEmpty(),table);
        }

        var accounts=new AccountService(store,clock(E));
        var core=new GrantService(store,clock(E));
        var ledger=new LedgerService(store,clock(E));
        var view=accounts.account("legacy");
        assertEquals(new OwnerRef("person","user-legacy"),view.account().owner());
        assertEquals(AccountStatus.ACTIVE,view.account().status());
        assertEquals(0,view.revision());
        assertNull(view.openedAt());
        assertTrue(accounts.history("legacy").isEmpty());
        assertEquals(2,accounts.account("foundation-only").account().scale());
        assertNull(accounts.account("foundation-only").openedAt());
        assertEquals(0,core.balance("foundation-only").units());
        assertEquals(123,new SqliteFoundationStore(db()).findBatch("metadata").orElseThrow().originalQuantity().units());
        var tx=ledger.page(new Ledger.Filter("legacy")).transactions();
        assertEquals(8,tx.size());
        var types=new HashSet<Ledger.Type>();
        for(var t:tx){
            types.add(t.ref().type());
        }
        assertEquals(EnumSet.allOf(Ledger.Type.class),types);
        assertEquals(q(80),ledger.historical("legacy",T.plusSeconds(6)).available());
        assertEquals(q(0),core.balance("legacy"));
        assertEquals(q(80),core.snapshot("legacy").assets().getFirst().registeredExpired());
        assertEquals(Ledger.Status.PASS,ledger.audit("legacy").status());
        assertEquals("g",core.grant(new GrantRequest(CALLER,"grant","legacy",List.of(
                new GrantItem("gift",S,q(100),new ValidityIntent(null,E),UsageScope.only(Set.of("compute")))))).id());
        assertEquals("c",core.consume(new ConsumptionRequest(CALLER,"consume","legacy",q(20),"compute",S)).id());
        assertEquals("f",core.freeze(new Reservation.Freeze(CALLER,"freeze","legacy",q(30),"compute",S,null)).id());
        assertEquals("s",core.act(new Reservation.Action(CALLER,"settle","legacy","f",q(10),S,Reservation.Mode.PARTIAL)).id());
        assertEquals("l",core.act(new Reservation.Action(CALLER,"release","legacy","f",q(20),S,Reservation.Mode.RELEASE)).id());
        assertEquals("r",core.refund(new Correction.Refund(CALLER,"refund","legacy",Correction.OriginalKind.CONSUMPTION,"c",q(20),S)).id());
        assertEquals("v",core.revoke(new Correction.Revoke(CALLER,"revoke","legacy","g",List.of(new ConsumptionAllocation("b",q(10))),S)).id());
        assertEquals("e",core.expire(new ExpirationRequest(CALLER,"expire","legacy")).id());
        assertEquals(upgradedRows,rows());
        error("ACCOUNT_ALREADY_EXISTS",()->accounts.open(new AccountLifecycle.Open("external","open","legacy",view.account().owner(),0,S)));

        var restrict=accounts.transition(change("restrict","legacy",AccountAction.RESTRICT,0));
        error("ACCOUNT_RESTRICTED",()->core.grant(new GrantRequest(CALLER,"new","legacy",List.of(new GrantItem("gift",S,q(1))))));
        var close=change("close","legacy",AccountAction.CLOSE,1);
        var rejected=assertThrows(AccountLifecycle.CloseRejected.class,()->accounts.transition(close));
        assertEquals(List.of(restrict),accounts.history("legacy"));
        assertTrue(rejected.blockers().stream().anyMatch(b->b.reason()==AccountLifecycle.CloseReason.REFUNDABLE
                && new Ledger.Ref(Ledger.Type.SETTLE,"s").equals(b.transaction())));
        core.refund(new Correction.Refund(CALLER,"refund-settle","legacy",Correction.OriginalKind.SETTLEMENT,"s",q(10),S));
        var closed=accounts.transition(close);
        var reopened=new SqliteGrantStore(db());
        var again=new AccountService(reopened,clock(E.plusSeconds(1)));
        assertEquals(AccountStatus.CLOSED,again.account("legacy").account().status());
        assertNull(again.account("legacy").openedAt());
        assertEquals(2,again.account("legacy").revision());
        assertEquals(List.of(restrict,closed),again.history("legacy"));
        assertEquals(closed,again.transition(close));
        assertEquals(q(90),new GrantService(reopened,clock(E)).snapshot("legacy").assets().getFirst().registeredExpired());
        var afterLedger=new LedgerService(reopened,clock(E));
        assertEquals(q(80),afterLedger.historical("legacy",T.plusSeconds(6)).available());
        assertEquals(9,afterLedger.page(new Ledger.Filter("legacy")).transactions().size());
        assertEquals(Ledger.Status.PASS,afterLedger.audit("legacy").status());
        assertEquals("c",new GrantService(reopened,clock(E)).consume(new ConsumptionRequest(CALLER,"consume","legacy",q(20),"compute",S)).id());
        integrity();
    }

    @Test void failedCloseProjectionRollsBackAndCanRetryOnUpgradedAccount() throws Exception {
        legacy();
        var store=new SqliteGrantStore(db());
        var accounts=new AccountService(store,clock(E));
        var before=rows();
        try(var c=connect();var s=c.createStatement()){
            s.executeUpdate("CREATE TRIGGER fail_close BEFORE INSERT ON account_state BEGIN SELECT RAISE(ABORT,'injected'); END");
        }
        var request=change("close-empty","foundation-only",AccountAction.CLOSE,0);
        assertThrows(StorageException.class,()->accounts.transition(request));
        assertEquals(before,rows());
        assertEquals(AccountStatus.ACTIVE,accounts.account("foundation-only").account().status());
        assertTrue(accounts.findTransition("external","close-empty").isEmpty());
        try(var c=connect();var s=c.createStatement()){
            s.executeUpdate("DROP TRIGGER fail_close");
        }
        assertEquals(AccountStatus.CLOSED,accounts.transition(request).after());
        assertEquals(1,accounts.history("foundation-only").size());
        integrity();
    }

    @Test void oldAccountRestrictionAndNewFreezeSerializeWithoutOrphanedReservation() throws Exception {
        legacy();
        // Rewind the fixture to its last pre-expiration commit, before starting concurrent operations.
        try(var c=connect();var sql=c.createStatement()){
            sql.executeUpdate("DELETE FROM expiration_entry");
            sql.executeUpdate("DELETE FROM expiration_scan");
        }
        var state=new AccountService(new SqliteGrantStore(db()),clock(T.plusSeconds(7)));
        var core=new GrantService(new SqliteGrantStore(db()),clock(T.plusSeconds(7)));
        var latch=new CountDownLatch(1);
        var pool=Executors.newFixedThreadPool(2);
        var freeze=new Reservation.Freeze(CALLER,"race-freeze","legacy",q(5),"compute",S,null);
        try {
            var a=pool.submit(()->{latch.await();return state.transition(change("race-restrict","legacy",AccountAction.RESTRICT,0));});
            var b=pool.submit(()->{
                latch.await();
                try{
                    return core.freeze(freeze).id();
                }catch(DomainException ex){
                    return ex.code();
                }
            });
            latch.countDown();
            assertEquals(AccountStatus.RESTRICTED,a.get(20,TimeUnit.SECONDS).after());
            String outcome=b.get(20,TimeUnit.SECONDS);
            if(outcome.equals("ACCOUNT_RESTRICTED")){
                assertTrue(core.findFreeze(CALLER,"race-freeze").isEmpty());
                assertEquals(q(80),core.balance("legacy"));
            }else{
                assertEquals(outcome,core.findFreeze(CALLER,"race-freeze").orElseThrow().id());
                assertEquals(outcome,core.freeze(freeze).id());
                assertEquals(q(75),core.balance("legacy"));
                assertEquals(q(5),core.snapshot("legacy").frozen());
            }
            error("ACCOUNT_RESTRICTED",()->core.freeze(new Reservation.Freeze(CALLER,"later","legacy",q(1),"compute",S,null)));
            assertEquals(Ledger.Status.PASS,new LedgerService(new SqliteGrantStore(db()),clock(T.plusSeconds(7))).audit("legacy").status());
            integrity();
        }finally{
            pool.shutdownNow();
        }
    }
}
