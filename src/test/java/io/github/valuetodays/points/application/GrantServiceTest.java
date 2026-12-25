package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.infrastructure.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class GrantServiceTest {
    @TempDir Path temp;
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-25T00:00:00Z"), ZoneOffset.UTC);

    private GrantService service(String name) {
        Path file = temp.resolve(name);
        var foundation = new SqliteFoundationStore(file);
        foundation.insertAccount(new PointsAccount("a", new OwnerRef("external", "one"), 2));
        foundation.insertAccount(new PointsAccount("b", new OwnerRef("external", "one"), 2));
        return new GrantService(new SqliteGrantStore(file), CLOCK);
    }

    private GrantItem item(long units, String nature) {
        return new GrantItem(nature, new SourceRef("arbitrary", "new-event", "same-reference"), new Quantity(units, 2));
    }

    @Test void grantsIndependentBatchesAndReplaysOriginalReceiptAfterReopen() {
        var svc = service("grant.db");
        var request = new GrantRequest("caller", "r1", "a", List.of(item(125, "paid"), item(50, "gift")));
        var first = svc.grant(request);
        assertEquals(175, first.balanceAfter().units());
        assertEquals(2, first.batches().size());
        assertNotEquals(first.batches().get(0).id(), first.batches().get(1).id());
        assertEquals(Instant.now(CLOCK), first.occurredAt());
        svc.grant(new GrantRequest("caller", "r2", "a", List.of(item(25, "paid"))));
        var reopened = new GrantService(new SqliteGrantStore(temp.resolve("grant.db")), CLOCK);
        assertEquals(first, reopened.grant(request));
        assertEquals(first, reopened.findGrant("caller", "r1").orElseThrow());
        assertEquals(200, reopened.balance("a").units());
        assertEquals(3, reopened.assets("a").size());
        assertEquals(0, reopened.balance("b").units());
        assertTrue(reopened.assets("b").isEmpty());
    }

    @Test void sameIdentityDifferentContentConflictsAcrossAccounts() {
        var svc = service("conflict.db");
        svc.grant(new GrantRequest("caller", "same", "a", List.of(item(100, "gift"))));
        for (var other : List.of(
                new GrantRequest("caller", "same", "a", List.of(item(101, "gift"))),
                new GrantRequest("caller", "same", "b", List.of(item(100, "gift"))))) {
            assertEquals("IDEMPOTENCY_CONFLICT", assertThrows(DomainException.class, () -> svc.grant(other)).code());
        }
        svc.grant(new GrantRequest("another-caller", "same", "b", List.of(item(10, "gift"))));
        assertEquals(100, svc.balance("a").units());
        assertEquals(10, svc.balance("b").units());
    }

    @Test void rejectsInvalidBatchAtomicallyAndDoesNotReserveIdentity() {
        var svc = service("invalid.db");
        var wrong = new GrantItem("gift", new SourceRef("x", "y", "z"), new Quantity(1, 0));
        assertEquals("UNIT_MISMATCH", assertThrows(DomainException.class,
                () -> svc.grant(new GrantRequest("caller", "r", "a", List.of(item(10, "gift"), wrong)))).code());
        assertEquals(0, svc.balance("a").units());
        assertTrue(svc.assets("a").isEmpty());
        assertTrue(svc.findGrant("caller", "r").isEmpty());
        svc.grant(new GrantRequest("caller", "r", "a", List.of(item(10, "gift"))));
        assertEquals(10, svc.balance("a").units());
    }

    @Test void rejectsOverflowAndMissingAccountWithoutMutation() {
        var svc = service("overflow.db");
        assertEquals("ACCOUNT_NOT_FOUND", assertThrows(DomainException.class, () -> svc.balance("missing")).code());
        assertEquals("ACCOUNT_NOT_FOUND", assertThrows(DomainException.class,
                () -> svc.grant(new GrantRequest("caller", "missing", "missing", List.of(item(1, "gift"))))).code());
        svc.grant(new GrantRequest("caller", "max", "a", List.of(item(Long.MAX_VALUE, "gift"))));
        assertEquals("QUANTITY_OVERFLOW", assertThrows(DomainException.class,
                () -> svc.grant(new GrantRequest("caller", "excess", "a", List.of(item(1, "gift"))))).code());
        assertEquals(Long.MAX_VALUE, svc.balance("a").units());
        assertEquals(1, svc.assets("a").size());
        assertTrue(svc.findGrant("caller", "excess").isEmpty());
    }

    @Test void rawFoundationBatchIsNotAnEffectiveGrant() {
        var svc = service("raw.db");
        var store = new SqliteFoundationStore(temp.resolve("raw.db"));
        store.insertOriginalBatch(store.findAccount("a").orElseThrow().defineBatch("raw", "gift",
                new SourceRef("raw", "raw", "raw"), new Quantity(999, 2)));
        assertEquals(0, svc.balance("a").units());
        assertTrue(svc.assets("a").isEmpty());
    }

    @Test void concurrentReplayAndIndependentGrantsNeverLoseUpdates() throws Exception {
        var svc = service("concurrent.db");
        var pool = Executors.newFixedThreadPool(6);
        try {
            var gate = new CountDownLatch(1);
            var futures = new java.util.ArrayList<Future<GrantReceipt>>();
            for (int n = 0; n < 12; n++) {
                String key = n < 6 ? "same" : "different-" + n;
                futures.add(pool.submit(() -> {
                    gate.await();
                    return svc.grant(new GrantRequest("caller", key, "a", List.of(item(1, "gift"))));
                }));
            }
            gate.countDown();
            var first = futures.get(0).get(15, TimeUnit.SECONDS);
            for (int i = 0; i < 6; i++) {
                assertEquals(first, futures.get(i).get(15, TimeUnit.SECONDS));
            }
            for (int i = 6; i < 12; i++) {
                futures.get(i).get(15, TimeUnit.SECONDS);
            }
            assertEquals(7, svc.balance("a").units());
            assertEquals(7, svc.assets("a").size());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void writeFailureAfterTransactionHeaderRollsBackAllBatches() throws Exception {
        var svc = service("rollback.db");
        var url = "jdbc:sqlite:" + temp.resolve("rollback.db").toAbsolutePath();
        try (var c = java.sql.DriverManager.getConnection(url); var stmt = c.createStatement()) {
            stmt.execute("""
                    CREATE TRIGGER force_failure BEFORE INSERT ON grant_batch
                    WHEN NEW.nature = 'fail' BEGIN SELECT RAISE(ABORT, 'injected failure'); END
                    """);
        }
        var command = new GrantRequest("caller", "r", "a", List.of(item(10, "gift"), item(20, "fail")));
        assertThrows(io.github.valuetodays.points.application.port.StorageException.class, () -> svc.grant(command));
        assertEquals(0, svc.balance("a").units());
        assertTrue(svc.assets("a").isEmpty());
        assertTrue(svc.findGrant("caller", "r").isEmpty());
        try (var c = java.sql.DriverManager.getConnection(url); var stmt = c.createStatement()) {
            stmt.execute("DROP TRIGGER force_failure");
        }
        assertEquals(30, svc.grant(command).balanceAfter().units());
    }
}
