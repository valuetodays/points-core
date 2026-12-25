package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.infrastructure.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.time.*;
import java.util.List;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class AccountServiceTest {
    @TempDir Path directory;
    static final Instant T = Instant.parse("2026-12-25T00:00:00Z");
    static final OwnerRef OWNER = new OwnerRef("unknown-owner-type","owner-x");
    static final SourceRef S = new SourceRef("external","account-setup","event-x");
    private Path db() { return directory.resolve("points.db"); }
    private AccountService at(Instant t) { return new AccountService(new SqliteGrantStore(db()),Clock.fixed(t,ZoneOffset.UTC)); }
    private GrantService grants(Instant t) { return new GrantService(new SqliteGrantStore(db()),Clock.fixed(t,ZoneOffset.UTC)); }
    private LedgerService ledger(Instant t) { return new LedgerService(new SqliteGrantStore(db()),Clock.fixed(t,ZoneOffset.UTC)); }
    private AccountLifecycle.Open open(String caller,String key,String account,int scale) {
        return new AccountLifecycle.Open(caller,key,account,OWNER,scale,S);
    }
    private void error(String code,Runnable operation) {
        assertEquals(code,assertThrows(DomainException.class,operation::run).code());
    }

    @Test void explicitOpeningCreatesEmptyAccountWithoutAssetTransaction() {
        var s=at(T);
        var request=open("onboarding","r1","a",2);
        var receipt=s.open(request);
        assertEquals(request,receipt.request());
        assertEquals(T,receipt.occurredAt());
        assertEquals(AccountStatus.ACTIVE,receipt.account().account().status());
        assertEquals(0,receipt.account().revision());
        assertEquals(receipt.account(),s.account("a"));
        assertEquals(new Quantity(0,2),grants(T).balance("a"));
        assertTrue(ledger(T).page(new Ledger.Filter("a")).transactions().isEmpty());
        assertEquals(Ledger.Status.PASS,ledger(T).audit("a").status());
    }

    @Test void sameOwnerCanHaveIndependentAccountsAndPrecisions() {
        var s=at(T);
        s.open(open("external","first","a",0));
        s.open(open("external","second","b",3));
        assertEquals(OWNER,s.account("a").account().owner());
        assertEquals(OWNER,s.account("b").account().owner());
        assertEquals(0,s.account("a").account().scale());
        assertEquals(3,s.account("b").account().scale());
        assertEquals(new Quantity(0,3),grants(T).balance("b"));
        grants(T).grant(new GrantRequest("external","first","a",List.of(new GrantItem("gift",S,new Quantity(10,0)))));
        assertEquals(new Quantity(10,0),grants(T).balance("a"));
        assertEquals(new Quantity(0,3),grants(T).balance("b"));
    }

    @Test void originalReceiptReplaysAfterReopeningAndLaterAssetMutation() {
        var request=open("external","same","a",0);
        var first=at(T).open(request);
        grants(T.plusSeconds(1)).grant(new GrantRequest("external","same","a",
                List.of(new GrantItem("gift",S,new Quantity(10,0)))));
        var later=at(T.plusSeconds(2));
        assertEquals(first,later.findOpen("external","same").orElseThrow());
        assertEquals(first,later.open(request));
        assertEquals(first.account(),later.account("a"));
        assertEquals(new Quantity(10,0),grants(T.plusSeconds(2)).balance("a"));
        assertEquals(1,ledger(T.plusSeconds(2)).page(new Ledger.Filter("a")).transactions().size());
    }

    @Test void requestConflictCoversFullSemanticIdentityAndDoesNotCreateOtherAccount() {
        var s=at(T);
        var first=s.open(open("external","same","a",0));
        error("IDEMPOTENCY_CONFLICT",()->s.open(open("external","same","b",0)));
        error("IDEMPOTENCY_CONFLICT",()->s.open(open("external","same","a",1)));
        error("IDEMPOTENCY_CONFLICT",()->s.open(new AccountLifecycle.Open("external","same","a",
                new OwnerRef("other","o"),0,S)));
        error("IDEMPOTENCY_CONFLICT",()->s.open(new AccountLifecycle.Open("external","same","a",OWNER,0,
                new SourceRef("external","account-setup","changed"))));
        error("ACCOUNT_NOT_FOUND",()->s.account("b"));
        assertEquals(first,s.findOpen("external","same").orElseThrow());
    }

    @Test void existingIdRejectsNewRequestWithoutOccupyingKey() {
        var s=at(T);
        s.open(open("external","one","a",0));
        error("ACCOUNT_ALREADY_EXISTS",()->s.open(open("external","two","a",0)));
        assertTrue(s.findOpen("external","two").isEmpty());
        s.open(open("external","two","b",0));
        s.open(open("another-caller","one","c",0));
        assertEquals("b",s.findOpen("external","two").orElseThrow().request().accountId());
        assertEquals("c",s.findOpen("another-caller","one").orElseThrow().request().accountId());
    }

    @Test void legacyAccountDoesNotAcquireInventedOpeningReceipt() {
        new SqliteFoundationStore(db()).insertAccount(new PointsAccount("legacy",OWNER,0));
        var s=at(T);
        assertEquals(AccountStatus.ACTIVE,s.account("legacy").account().status());
        assertEquals(0,s.account("legacy").revision());
        assertNull(s.account("legacy").openedAt());
        error("ACCOUNT_ALREADY_EXISTS",()->s.open(open("external","legacy","legacy",0)));
        assertTrue(s.findOpen("external","legacy").isEmpty());
    }

    @Test void failedGrantBeforeOpeningNeverCreatesAccountOrOccupiesGrantIdentity() {
        var req=new GrantRequest("external","r","a",List.of(new GrantItem("gift",S,new Quantity(5,0))));
        error("ACCOUNT_NOT_FOUND",()->grants(T).grant(req));
        error("ACCOUNT_NOT_FOUND",()->at(T).account("a"));
        assertTrue(grants(T).findGrant("external","r").isEmpty());
        at(T).open(open("external","r","a",0));
        assertEquals(new Quantity(5,0),grants(T).grant(req).balanceAfter());
        assertTrue(at(T).findOpen("external","r").isPresent());
    }

    @Test void concurrentSameAccountDifferentRequestsOnlyOneSucceeds() throws Exception {
        var a=at(T); var b=at(T);
        var pool=Executors.newFixedThreadPool(2);
        var go=new CountDownLatch(1);
        try {
            var first=pool.submit(()->attempt(a,open("external","r1","shared",0),go));
            var second=pool.submit(()->attempt(b,open("external","r2","shared",0),go));
            go.countDown();
            var outcomes=List.of(first.get(20,TimeUnit.SECONDS),second.get(20,TimeUnit.SECONDS));
            assertEquals(1,outcomes.stream().filter("OK"::equals).count());
            assertEquals(1,outcomes.stream().filter("ACCOUNT_ALREADY_EXISTS"::equals).count());
            assertEquals(1,List.of(a.findOpen("external","r1"),a.findOpen("external","r2")).stream().filter(java.util.Optional::isPresent).count());
            assertEquals("shared",a.account("shared").account().id());
        } finally {
            pool.shutdownNow();
        }
    }
    private String attempt(AccountService service,AccountLifecycle.Open request,CountDownLatch start) throws Exception {
        start.await();
        try {
            service.open(request);
            return "OK";
        } catch (DomainException e) {
            return e.code();
        }
    }

    @Test void failedReceiptWriteRollsBackAccountAndAllowsOriginalRequestRetry() throws Exception {
        var service=at(T);
        var request=open("external","rollback","rollback-account",0);
        try (var cn=java.sql.DriverManager.getConnection("jdbc:sqlite:"+db()); var s=cn.createStatement()) {
            s.executeUpdate("CREATE TRIGGER reject_open_receipt BEFORE INSERT ON account_open BEGIN SELECT RAISE(ABORT,'injected failure'); END");
        }
        assertThrows(io.github.valuetodays.points.application.port.StorageException.class,()->service.open(request));
        error("ACCOUNT_NOT_FOUND",()->service.account("rollback-account"));
        assertTrue(service.findOpen("external","rollback").isEmpty());
        try (var cn=java.sql.DriverManager.getConnection("jdbc:sqlite:"+db()); var s=cn.createStatement()) {
            s.executeUpdate("DROP TRIGGER reject_open_receipt");
        }
        var success=at(T.plusSeconds(1)).open(request);
        assertEquals(T.plusSeconds(1),success.occurredAt());
        assertEquals(success,at(T.plusSeconds(2)).findOpen("external","rollback").orElseThrow());
    }

    @Test void concurrentSameRequestReturnsOneOriginalReceipt() throws Exception {
        var a=at(T); var b=at(T.plusSeconds(1));
        var request=open("external","shared","account",2);
        var pool=Executors.newFixedThreadPool(2);
        var start=new CountDownLatch(1);
        try {
            var first=pool.submit(()->{ start.await(); return a.open(request); });
            var second=pool.submit(()->{ start.await(); return b.open(request); });
            start.countDown();
            var original=first.get(20,TimeUnit.SECONDS);
            assertEquals(original,second.get(20,TimeUnit.SECONDS));
            assertEquals(original,a.findOpen("external","shared").orElseThrow());
            assertEquals(original.account(),b.account("account"));
            assertTrue(ledger(T.plusSeconds(2)).page(new Ledger.Filter("account")).transactions().isEmpty());
        } finally {
            pool.shutdownNow();
        }
    }
}
