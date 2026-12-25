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

class ConsumptionServiceTest {
    @TempDir Path temp;
    static final Instant T = Instant.parse("2026-12-25T00:00:00Z");
    static final Instant A = T.plusSeconds(3600);
    private Path setup() {
        Path db = temp.resolve("points.db");
        var store = new SqliteFoundationStore(db);
        store.insertAccount(new PointsAccount("a", new OwnerRef("external", "one"), 0));
        return db;
    }

    private GrantService service(Path db, Instant t) {
        return new GrantService(new SqliteGrantStore(db), Clock.fixed(t, ZoneOffset.UTC));
    }

    private GrantItem item(String label, long units, Instant end) {
        return new GrantItem("gift", new SourceRef("external", "award", label), new Quantity(units, 0),
                new ValidityIntent(null, end));
    }

    private GrantRequest grant(String key, GrantItem... items) {
        return new GrantRequest("caller", key, "a", List.of(items));
    }

    private ConsumptionRequest consume(String key, long units) {
        return new ConsumptionRequest("caller", key, "a", new Quantity(units, 0), null,
                new SourceRef("external", "service", "one-event"));
    }

    @Test void s001LegacySchemaAndReceiptRemainCompatible() throws Exception {
        var db = setup();
        var svc = service(db, T);
        var permanent = svc.grant(grant("perm", item("perm", 40, null)));
        var finite = svc.grant(grant("finite", item("finite", 30, A)));
        var oldExpiration = service(db, A).expire(new ExpirationRequest("caller", "old-e", "a"));
        // Remove only EXP-04 additions to recreate an EXP-03-shaped SQLite file.
        try (var cn = DriverManager.getConnection("jdbc:sqlite:" + db); var st = cn.createStatement()) {
            st.execute("DROP TABLE IF EXISTS consumption_entry");
            st.execute("DROP TABLE IF EXISTS consumption_tx");
            st.execute("DROP TABLE IF EXISTS consumption_policy_rank");
            st.execute("DROP TABLE IF EXISTS consumption_policy");
            st.execute("DROP TABLE IF EXISTS grant_scope");
            st.execute("DROP INDEX IF EXISTS grant_batch_identity_account_scale");
        }
        var reopened = service(db, A);
        assertEquals(permanent, reopened.findGrant("caller", "perm").orElseThrow());
        assertEquals(finite, reopened.findGrant("caller", "finite").orElseThrow());
        assertEquals(oldExpiration, reopened.findExpiration("caller", "old-e").orElseThrow());
        assertEquals(40, reopened.eligibleBalance("a", "new-purpose").eligible().units());
        var receipt = reopened.consume(consume("c", 15));
        assertEquals(permanent.batches().getFirst().id(), receipt.allocations().getFirst().batchId());
        assertEquals(25, receipt.balanceAfter().units());
        assertEquals(oldExpiration, reopened.expire(new ExpirationRequest("caller", "old-e", "a")));
        assertEquals(permanent, reopened.grant(grant("perm", item("perm", 40, null))));
    }

    @Test void s039IndependentConcurrentConsumersCannotOverdraw() throws Exception {
        var db = setup();
        var svc = service(db, T);
        svc.grant(grant("g", item("x", 100, null)));
        var pool = Executors.newFixedThreadPool(6);
        try {
            var gate = new CountDownLatch(1);
            var futures = new ArrayList<Future<Boolean>>();
            for (int i = 0; i < 8; i++) {
                String key = "c" + i;
                futures.add(pool.submit(() -> {
                    gate.await();
                    try {
                        svc.consume(consume(key, 60));
                        return true;
                    } catch (DomainException ex) {
                        assertEquals("INSUFFICIENT_BALANCE", ex.code());
                        assertTrue(svc.findConsumption("caller", key).isEmpty());
                        return false;
                    }
                }));
            }
            gate.countDown();
            int successes = 0;
            for (var f : futures) {
                if (f.get(15, TimeUnit.SECONDS)) {
                    successes++;
                }
            }
            assertEquals(1, successes);
            assertEquals(40, svc.balance("a").units());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void s040ConcurrentSameIdentityReplaysSingleReceipt() throws Exception {
        var db = setup();
        var svc = service(db, T);
        svc.grant(grant("g", item("x", 100, null)));
        var pool = Executors.newFixedThreadPool(6);
        try {
            var gate = new CountDownLatch(1);
            var futures = new ArrayList<Future<ConsumptionReceipt>>();
            for (int i = 0; i < 12; i++) {
                futures.add(pool.submit(() -> {
                    gate.await();
                    return svc.consume(consume("same", 60));
                }));
            }
            gate.countDown();
            var first = futures.getFirst().get(15, TimeUnit.SECONDS);
            for (var f : futures) {
                assertEquals(first, f.get(15, TimeUnit.SECONDS));
            }
            assertEquals(40, svc.balance("a").units());
            assertEquals(first, svc.findConsumption("caller", "same").orElseThrow());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void s041ConsumptionAndExpirationCompetingConserveOriginalQuantity() throws Exception {
        var db = setup();
        var before = service(db, T);
        before.grant(grant("g", item("x", 100, A)));
        var after = service(db, A);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var gate = new CountDownLatch(1);
            var consumer = pool.submit(() -> {
                gate.await();
                try {
                    return before.consume(consume("c", 60)).request().quantity().units();
                } catch (DomainException ex) {
                    assertEquals("INSUFFICIENT_BALANCE", ex.code());
                    return 0L;
                }
            });
            var expiration = pool.submit(() -> {
                gate.await();
                return after.expire(new ExpirationRequest("caller", "e", "a"));
            });
            gate.countDown();
            long consumed = consumer.get(15, TimeUnit.SECONDS);
            long expired = expiration.get(15, TimeUnit.SECONDS).batches().getFirst().quantity().units();
            assertEquals(100, consumed + expired);
            var asset = after.snapshot("a").assets().getFirst();
            assertEquals(consumed, asset.consumed().units());
            assertEquals(expired, asset.expired().units());
            assertEquals(expired, asset.registeredExpired().units());
            assertEquals(0, after.balance("a").units());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void s042FailureAfterFirstAllocationRollsBackEntireTransaction() throws Exception {
        var db = setup();
        var svc = service(db, T);
        svc.grant(grant("g", item("x", 10, null), item("y", 10, null)));
        try (var cn = DriverManager.getConnection("jdbc:sqlite:" + db); var st = cn.createStatement()) {
            st.execute("""
                    CREATE TRIGGER fail_second BEFORE INSERT ON consumption_entry WHEN NEW.ordinal=1
                    BEGIN SELECT RAISE(ABORT, 'injected failure'); END
                    """);
        }
        assertThrows(StorageException.class, () -> svc.consume(consume("c", 15)));
        assertTrue(svc.findConsumption("caller", "c").isEmpty());
        assertEquals(20, svc.balance("a").units());
        assertTrue(svc.snapshot("a").assets().stream().allMatch(a -> a.consumed().units() == 0));
        try (var cn = DriverManager.getConnection("jdbc:sqlite:" + db); var st = cn.createStatement()) {
            st.execute("DROP TRIGGER fail_second");
        }
        var result = svc.consume(consume("c", 15));
        assertEquals(2, result.allocations().size());
        assertEquals(5, svc.balance("a").units());
    }

    @Test void s022SameInstantDifferentGrantIdsUseStableTieBreak() {
        var db = setup();
        var svc = service(db, T);
        var first = svc.grant(grant("one", item("x", 5, null)));
        var second = svc.grant(grant("two", item("y", 5, null)));
        var expected = List.of(first, second).stream().min(Comparator.comparing(GrantReceipt::id)).orElseThrow();
        var receipt = service(db, T).consume(consume("c", 5));
        assertEquals(expected.batches().getFirst().id(), receipt.allocations().getFirst().batchId());
    }

    @Test void versionCannotBeReusedForDifferentPolicyDefinition() {
        var db = setup();
        var svc = service(db, T);
        svc.grant(grant("g", item("x", 10, null)));
        var first = svc.consume(consume("c", 1));
        var altered = new GrantService(new SqliteGrantStore(db), Clock.fixed(T, ZoneOffset.UTC),
                new DeductionPolicy("v1", Map.of("paid", 0), 0));
        assertEquals(first, altered.consume(consume("c", 1)));
        assertEquals("POLICY_VERSION_CONFLICT", assertThrows(DomainException.class,
                () -> altered.consume(consume("new", 1))).code());
        assertTrue(altered.findConsumption("caller", "new").isEmpty());
        assertEquals(9, svc.balance("a").units());
    }

    @Test void queryDoesNotRecordConsumptionOrExpirationAndDefaultScopeIsEquivalent() throws Exception {
        var db = setup();
        var svc = service(db, T);
        var req = grant("g", item("x", 10, A));
        var first = svc.grant(req);
        var explicit = grant("g", new GrantItem("gift", new SourceRef("external", "award", "x"),
                new Quantity(10, 0), new ValidityIntent(null, A), UsageScope.ANY));
        assertEquals(first, svc.grant(explicit));
        service(db, A).eligibleBalance("a", "scope");
        try (var cn = DriverManager.getConnection("jdbc:sqlite:" + db); var st = cn.createStatement();
             var r = st.executeQuery("SELECT (SELECT count(*) FROM consumption_tx)+(SELECT count(*) FROM expiration_scan)")) {
            assertTrue(r.next());
            assertEquals(0, r.getInt(1));
        }
    }
}
