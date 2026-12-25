package io.github.valuetodays.points.marketing.infrastructure;

import io.github.valuetodays.points.marketing.application.CampaignAdministration;
import io.github.valuetodays.points.marketing.domain.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class SqliteCampaignRepositoryTest {
    @TempDir Path directory;
    private static final Instant T = Instant.parse("2026-01-01T00:00:00Z");
    private static final CampaignConfig GOOD = new CampaignConfig("registration.completed", 100L, 0, T, T.plusSeconds(120));

    private Path database() {
        return directory.resolve("marketing.sqlite");
    }

    private SqliteCampaignRepository open() {
        return new SqliteCampaignRepository(database());
    }

    private static CampaignAdministration app(Instant at) {
        return new CampaignAdministration((actor, id, action) -> actor.equals("ops"),
                Clock.fixed(at, ZoneOffset.UTC), Set.of("registration.completed"));
    }

    private void save(SqliteCampaignRepository repo, long version, CampaignConfig config, Instant at) {
        repo.change("a", version, c -> { app(at).saveDraft(c, config, version, "ops", "draft"); return null; });
    }

    private CampaignRevision publish(SqliteCampaignRepository repo, long version, Instant at) {
        return repo.change("a", version, c -> app(at).publish(c, version, "ops", "publish"));
    }

    @Test
    void incompleteDraftRoundTripsExactlyIncludingInvalidTimestamp() {
        var repo = open();
        repo.create("a");
        var invalid = new CampaignConfig(null, null, 99, T.plusNanos(1), null);
        save(repo, 0, invalid, T);
        var c = open().find("a").orElseThrow();
        assertEquals(invalid, c.draft().orElseThrow());
        assertEquals(1L, c.version());
        assertEquals(Campaign.Status.DRAFT, c.statusAt(T));
        assertEquals(List.of("EVENT_TYPE_REQUIRED", "REWARD_UNITS_INVALID", "SCALE_INVALID", "START_INVALID", "END_INVALID"),
                c.previewPublication(1, T).problems());
        assertEquals("draft", c.operations().get(0).reason());
    }

    @Test
    void reopenedHistoryRetainsRevisionsPauseResumeEndAndDraft() {
        var repo = open();
        repo.create("a");
        save(repo, 0, GOOD, T);
        var first = publish(open(), 1, T);
        open().change("a", 2, c -> { app(T.plusSeconds(2)).pause(c, 2, "ops", "pause"); return null; });
        var next = new CampaignConfig("registration.completed", 200L, 0, T, T.plusSeconds(120));
        save(open(), 3, next, T.plusSeconds(3));
        var second = publish(open(), 4, T.plusSeconds(4));
        open().change("a", 5, c -> { app(T.plusSeconds(5)).resume(c, 5, "ops", "resume"); return null; });
        save(open(), 6, next, T.plusSeconds(6));
        open().change("a", 7, c -> { app(T.plusSeconds(7)).end(c, 7, "ops", "end"); return null; });
        var c = open().find("a").orElseThrow();
        assertEquals(8L, c.version());
        assertEquals(List.of(first, second), c.revisions());
        assertEquals(next, c.draft().orElseThrow());
        assertEquals(Campaign.Status.ACTIVE, c.statusAt(T));
        assertEquals(Campaign.Status.PAUSED, c.statusAt(T.plusSeconds(4)));
        assertEquals(Campaign.Status.ACTIVE, c.statusAt(T.plusSeconds(5)));
        assertEquals(Campaign.Status.ENDED, c.statusAt(T.plusSeconds(7)));
        assertEquals(1L, c.revisionAt(T.plusSeconds(3)).orElseThrow().number());
        assertEquals(2L, c.revisionAt(T.plusSeconds(4)).orElseThrow().number());
        assertEquals(8, c.operations().size());
        assertEquals(new CampaignOperation(CampaignOperation.Type.END, 8, 2, T.plusSeconds(7), "ops", "end"), c.operations().get(7));
    }

    @Test
    void staleVersionCannotExecuteCallbackOrWrite() {
        var r = open();
        r.create("a");
        save(r, 0, GOOD, T);
        assertEquals("VERSION_CONFLICT", assertThrows(CampaignException.class,
                () -> open().change("a", 0, c -> fail("stale callback executed"))).code());
        assertEquals(1L, open().find("a").orElseThrow().version());
        assertTrue(open().find("a").orElseThrow().revisions().isEmpty());
    }

    @Test
    void twoConcurrentPublishersExactlyOneCommits() throws Exception {
        var r = open();
        r.create("a");
        save(r, 0, GOOD, T);
        var first = open();
        var second = open();
        var ready = new CountDownLatch(2);
        var go = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var futures = List.of(first, second).stream().map(repo -> executor.submit(() -> {
                ready.countDown();
                if (!go.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("start timeout");
                }
                try {
                    publish(repo, 1, T);
                    return "COMMITTED";
                } catch (CampaignException ex) {
                    return ex.code();
                }
            })).toList();
            try {
                assertTrue(ready.await(5, TimeUnit.SECONDS));
            } finally {
                go.countDown();
            }
            var results = new java.util.ArrayList<String>();
            for (var future : futures) {
                results.add(future.get(15, TimeUnit.SECONDS));
            }
            assertEquals(List.of("COMMITTED", "VERSION_CONFLICT"), results.stream().sorted().toList());
        }
        var c = open().find("a").orElseThrow();
        assertEquals(2L, c.version());
        assertEquals(1, c.revisions().size());
        assertEquals(2, c.operations().size());
    }

    @Test
    void exceptionAfterMutationRollsBackHeaderAndJournal() {
        var r = open();
        r.create("a");
        save(r, 0, GOOD, T);
        assertThrows(IllegalArgumentException.class, () -> r.change("a", 1, c -> {
            app(T).publish(c, 1, "ops", "release");
            throw new IllegalArgumentException("injected failure");
        }));
        var c = open().find("a").orElseThrow();
        assertEquals(1L, c.version());
        assertEquals(GOOD, c.draft().orElseThrow());
        assertEquals(1, c.operations().size());
        assertTrue(c.revisions().isEmpty());
        assertEquals(1L, publish(open(), 1, T).number());
    }

    @Test
    void databaseAbortRollsBackVersionAndPublication() throws Exception {
        var r = open();
        r.create("a");
        save(r, 0, GOOD, T);
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database()); var statement = connection.createStatement()) {
            statement.executeUpdate("CREATE TRIGGER injected_abort BEFORE INSERT ON marketing_campaign_operation WHEN NEW.kind = 'PUBLISH' BEGIN SELECT RAISE(ABORT, 'injected'); END");
        }
        assertThrows(IllegalStateException.class, () -> publish(r, 1, T));
        var c = open().find("a").orElseThrow();
        assertEquals(1L, c.version());
        assertEquals(1, c.operations().size());
        assertEquals(GOOD, c.draft().orElseThrow());
        assertTrue(c.revisions().isEmpty());
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database()); var statement = connection.createStatement()) {
            statement.executeUpdate("DROP TRIGGER injected_abort");
        }
        assertEquals(1L, publish(open(), 1, T).number());
    }

    @Test
    void unauthorizedOrInvalidChangeDoesNotLeaveVersionReservation() {
        var r = open();
        r.create("a");
        assertEquals("FORBIDDEN", assertThrows(CampaignException.class, () -> r.change("a", 0, c -> {
            app(T).saveDraft(c, GOOD, 0, "outsider", "unauthorized");
            return null;
        })).code());
        assertEquals(0L, open().find("a").orElseThrow().version());
        save(r, 0, GOOD, T);
        assertEquals("INVALID_AUDIT", assertThrows(CampaignException.class, () -> r.change("a", 1,
                c -> app(T).publish(c, 1, "ops", null))).code());
        assertEquals(1L, open().find("a").orElseThrow().version());
    }

    @Test
    void rejectsUnauditedNoopAndMultipleMutations() {
        var r = open();
        r.create("a");
        assertEquals("INVALID_PERSISTED_OPERATION", assertThrows(CampaignException.class,
                () -> r.change("a", 0, c -> null)).code());
        assertEquals("INVALID_PERSISTED_OPERATION", assertThrows(CampaignException.class,
                () -> r.change("a", 0, c -> { c.saveDraft(GOOD, 0, T); return null; })).code());
        assertEquals("INVALID_PERSISTED_OPERATION", assertThrows(CampaignException.class,
                () -> r.change("a", 0, c -> {
                    app(T).saveDraft(c, GOOD, 0, "ops", "draft");
                    app(T).publish(c, 1, "ops", "publish");
                    return null;
                })).code());
        assertEquals(0L, open().find("a").orElseThrow().version());
        assertTrue(open().find("a").orElseThrow().operations().isEmpty());
    }

    @Test
    void detachedReadsAreNotAutomaticallyPersistedAndCampaignsAreIsolated() {
        var r = open();
        r.create("a");
        r.create("b");
        save(r, 0, GOOD, T);
        var c = r.find("a").orElseThrow();
        app(T).publish(c, 1, "ops", "detached");
        assertEquals(1L, open().find("a").orElseThrow().version());
        assertEquals(0L, open().find("b").orElseThrow().version());
        assertTrue(open().find("missing").isEmpty());
        assertEquals("CAMPAIGN_EXISTS", assertThrows(CampaignException.class, () -> r.create("a")).code());
        assertEquals("CAMPAIGN_NOT_FOUND", assertThrows(CampaignException.class,
                () -> r.change("missing", 0, ignored -> null)).code());
    }

    @Test
    void corruptedJournalCannotBeSilentlyLoaded() throws Exception {
        var r = open();
        r.create("a");
        save(r, 0, GOOD, T);
        publish(r, 1, T);
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database()); var statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM marketing_campaign_operation WHERE campaign_id='a' AND op_version=1");
        }
        assertThrows(IllegalStateException.class, () -> open().find("a"));
        assertThrows(IllegalStateException.class, () -> open().change("a", 2, c -> fail("corruption ignored")));
    }
}
