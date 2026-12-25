package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.infrastructure.*;
import io.github.valuetodays.points.application.port.StorageException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.*;
import java.util.List;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class LifecycleServiceTest {
    @TempDir Path temp;
    static final Instant T = Instant.parse("2026-12-25T00:00:00Z");
    static final Instant A = T.plusSeconds(3600);
    static final Instant B = A.plusSeconds(3600);
    private Path setup() {
        Path db = temp.resolve("points.db");
        var store = new SqliteFoundationStore(db);
        store.insertAccount(new PointsAccount("a", new OwnerRef("external", "one"), 0));
        store.insertAccount(new PointsAccount("b", new OwnerRef("external", "two"), 0));
        return db;
    }
    private GrantService service(Path db, Instant t) {
        return new GrantService(new SqliteGrantStore(db), Clock.fixed(t, ZoneOffset.UTC));
    }
    private GrantItem item(long units, Instant from, Instant end) {
        return new GrantItem("gift", new SourceRef("external", "award", "x"), new Quantity(units, 0),
                new ValidityIntent(from, end));
    }
    private GrantRequest grant(String key, GrantItem... items) {
        return new GrantRequest("caller", key, "a", List.of(items));
    }
    private ExpirationRequest scan(String key) {
        return new ExpirationRequest("caller", key, "a");
    }

    @Test void s009AndS011PreserveIntentEffectiveTimeAndActualRegistration() {
        var db = setup();
        var req = grant("g", item(10, T.minusSeconds(50), A), item(20, null, null));
        var receipt = service(db, T).grant(req);
        assertEquals(T, receipt.windows().get(0).effectiveAt());
        assertEquals(T.minusSeconds(50), receipt.windows().get(0).intent().requestedStart());
        var svc = service(db, B);
        var first = svc.expire(scan("g")); // same identity is legal in a different operation domain.
        assertEquals(B, first.registeredAt());
        assertEquals(1, first.batches().size());
        assertEquals(A, first.batches().getFirst().expiresAt());
        assertEquals(new Quantity(10, 0), first.batches().getFirst().quantity());
        assertEquals(receipt.batches().getFirst().id(), first.batches().getFirst().batchId());
        assertEquals(receipt, svc.grant(req));
        assertEquals(20, svc.balance("a").units());
        assertEquals("IDEMPOTENCY_CONFLICT", assertThrows(DomainException.class,
                () -> svc.expire(new ExpirationRequest("caller", "g", "b"))).code());
        assertEquals(first, svc.findExpiration("caller", "g").orElseThrow());
    }

    @Test void s014ConcurrentScansRegisterEachBatchOnce() throws Exception {
        var db = setup();
        service(db, T).grant(grant("g", item(5, null, A), item(6, null, A)));
        var svc = service(db, A);
        var pool = Executors.newFixedThreadPool(6);
        try {
            var latch = new CountDownLatch(1);
            var futures = new java.util.ArrayList<Future<ExpirationReceipt>>();
            for (int i = 0; i < 12; i++) {
                String key = "scan-" + i;
                futures.add(pool.submit(() -> {
                    latch.await();
                    return svc.expire(scan(key));
                }));
            }
            latch.countDown();
            int total = 0;
            for (var f : futures) {
                total += f.get(15, TimeUnit.SECONDS).batches().size();
            }
            assertEquals(2, total);
            assertEquals(0, svc.balance("a").units());
            assertEquals(2, svc.snapshot("a").assets().stream().filter(a -> a.registeredAt() != null).count());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void s015FailureAfterFirstEntryRollsBackReceiptAndAllEntries() throws Exception {
        var db = setup();
        var original = service(db, T).grant(grant("g", item(5, null, A), item(6, null, A)));
        var svc = service(db, B);
        try (var c = DriverManager.getConnection("jdbc:sqlite:" + db); var stmt = c.createStatement()) {
            stmt.execute("""
                    CREATE TRIGGER force_expire_failure BEFORE INSERT ON expiration_entry
                    WHEN NEW.ordinal = 1 BEGIN SELECT RAISE(ABORT, 'injected error'); END
                    """);
        }
        assertThrows(StorageException.class, () -> svc.expire(scan("e")));
        assertTrue(svc.findExpiration("caller", "e").isEmpty());
        assertEquals(0, svc.balance("a").units());
        assertTrue(svc.snapshot("a").assets().stream().allMatch(a ->
                a.state() == AssetState.EXPIRED && a.registeredAt() == null));
        try (var c = DriverManager.getConnection("jdbc:sqlite:" + db); var stmt = c.createStatement()) {
            stmt.execute("DROP TRIGGER force_expire_failure");
        }
        assertEquals(2, svc.expire(scan("e")).batches().size());
        assertEquals(original, svc.findGrant("caller", "g").orElseThrow());
    }

    @Test void s026ReadsUnmodifiedExp02DatabaseAndReplaysOriginalGrant() throws Exception {
        var db = setup();
        // The exact EXP-02 ledger schema, with a historical nanosecond receipt.
        String oldTime = "2026-12-24T00:00:00.123456789Z";
        try (var c = DriverManager.getConnection("jdbc:sqlite:" + db); var s = c.createStatement()) {
            s.execute("PRAGMA foreign_keys=ON");
            s.execute("""
                    CREATE TABLE grant_tx (
                        id TEXT PRIMARY KEY NOT NULL, caller TEXT NOT NULL, request_id TEXT NOT NULL,
                        account_id TEXT NOT NULL, scale INTEGER NOT NULL, occurred_at TEXT NOT NULL,
                        balance_after INTEGER NOT NULL CHECK(balance_after >= 0),
                        UNIQUE(caller, request_id), UNIQUE(id, account_id, scale),
                        FOREIGN KEY(account_id, scale) REFERENCES account(id, scale)
                    ) STRICT
                    """);
            s.execute("""
                    CREATE TABLE grant_batch (
                        id TEXT PRIMARY KEY NOT NULL, grant_id TEXT NOT NULL,
                        ordinal INTEGER NOT NULL CHECK(ordinal >= 0), account_id TEXT NOT NULL,
                        scale INTEGER NOT NULL, nature TEXT NOT NULL, source_domain TEXT NOT NULL,
                        source_type TEXT NOT NULL, source_reference TEXT NOT NULL,
                        units INTEGER NOT NULL CHECK(units > 0), UNIQUE(grant_id, ordinal),
                        FOREIGN KEY(grant_id,account_id,scale) REFERENCES grant_tx(id,account_id,scale)
                    ) STRICT
                    """);
            s.execute("INSERT INTO grant_tx VALUES ('old','caller','g','a',0,'" + oldTime + "',50)");
            s.execute("INSERT INTO grant_batch VALUES ('old-batch','old',0,'a',0,'gift','external','award','x',50)");
        }
        var svc = service(db, B);
        var req = new GrantRequest("caller", "g", "a", List.of(
                new GrantItem("gift", new SourceRef("external", "award", "x"), new Quantity(50, 0))));
        var receipt = svc.grant(req);
        assertEquals("old", receipt.id());
        assertEquals(Instant.parse(oldTime), receipt.occurredAt());
        assertEquals(Instant.parse(oldTime), receipt.windows().getFirst().effectiveAt());
        assertNull(receipt.windows().getFirst().intent().expiresAt());
        assertEquals(50, svc.balance("a").units());
        assertTrue(svc.expire(scan("e")).batches().isEmpty());
        var next = svc.grant(grant("new", item(5, null, null)));
        assertEquals(55, next.balanceAfter().units());
        try (var c = DriverManager.getConnection("jdbc:sqlite:" + db); var s = c.createStatement();
             var r = s.executeQuery("SELECT occurred_at,balance_after FROM grant_tx WHERE id='old'")) {
            assertTrue(r.next());
            assertEquals(oldTime, r.getString(1));
            assertEquals(50, r.getLong(2));
        }
    }

    @Test void clockIsSampledOnceAndTruncatedToMicroseconds() {
        var db = setup();
        var count = new java.util.concurrent.atomic.AtomicInteger();
        Clock clock = new Clock() {
            @Override public ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(ZoneId zone) { return this; }
            @Override public Instant instant() {
                return T.plusNanos(123456789L).plusSeconds(count.getAndIncrement());
            }
        };
        var svc = new GrantService(new SqliteGrantStore(db), clock);
        var receipt = svc.grant(grant("g", item(5, null, A), item(6, null, A)));
        assertEquals(1, count.get());
        assertEquals(T.plusNanos(123456000L), receipt.occurredAt());
        assertEquals(receipt.windows().getFirst().effectiveAt(), receipt.windows().getLast().effectiveAt());
        var snapshot = svc.snapshot("a");
        assertEquals(2, count.get());
        assertEquals(T.plusSeconds(1).plusNanos(123456000L), snapshot.observedAt());
    }
}
