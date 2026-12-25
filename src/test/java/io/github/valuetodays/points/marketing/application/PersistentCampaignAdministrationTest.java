package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.*;
import io.github.valuetodays.points.marketing.infrastructure.SqliteCampaignRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static io.github.valuetodays.points.marketing.application.CampaignAuthorization.Action.*;
import static org.junit.jupiter.api.Assertions.*;

class PersistentCampaignAdministrationTest {
    @TempDir Path directory;
    private static final Instant T = Instant.parse("2026-01-01T00:00:00Z");
    private static final CampaignConfig GOOD = new CampaignConfig("registration.completed", 100L, 0, T, T.plusSeconds(60));
    private Path db() { return directory.resolve("marketing.db"); }
    private SqliteCampaignRepository repo() { return new SqliteCampaignRepository(db()); }
    private PersistentCampaignAdministration app(Instant at) {
        return new PersistentCampaignAdministration(repo(), (actor, id, action) -> actor.equals("ops")
                || actor.equals("reader") && (action == READ || action == PREVIEW),
                Clock.fixed(at, ZoneOffset.UTC), Set.of("registration.completed"));
    }

    @Test
    void createDraftIsAtomicAuthorizedAndReopenable() {
        var a = app(T);
        assertEquals("FORBIDDEN", assertThrows(CampaignException.class,
                () -> a.createDraft("a", GOOD, "reader", "create")).code());
        assertTrue(repo().find("a").isEmpty());
        assertEquals("INVALID_AUDIT", assertThrows(CampaignException.class,
                () -> a.createDraft("a", GOOD, "ops", null)).code());
        assertTrue(repo().find("a").isEmpty());
        a.createDraft("a", GOOD, "ops", "initial");
        var v = app(T).read("a", "reader");
        assertEquals(1L, v.version());
        assertEquals(Campaign.Status.DRAFT, v.status());
        assertEquals(GOOD, v.draft().orElseThrow());
        assertEquals(new CampaignOperation(CampaignOperation.Type.SAVE_DRAFT, 1, 0, T, "ops", "initial"), v.operations().getFirst());
        assertEquals("CAMPAIGN_EXISTS", assertThrows(CampaignException.class,
                () -> a.createDraft("a", GOOD, "ops", "duplicate")).code());
        assertEquals(1L, app(T).read("a", "reader").version());
    }

    @Test
    void sqlFailureDuringInitialDraftDoesNotLeaveEmptyCampaign() throws Exception {
        var a = app(T);
        try (var c = DriverManager.getConnection("jdbc:sqlite:" + db()); var s = c.createStatement()) {
            s.executeUpdate("CREATE TRIGGER fail_initial BEFORE INSERT ON marketing_campaign_operation BEGIN SELECT RAISE(ABORT, 'failure'); END");
        }
        assertThrows(IllegalStateException.class, () -> a.createDraft("a", GOOD, "ops", "initial"));
        assertTrue(repo().find("a").isEmpty());
        try (var c = DriverManager.getConnection("jdbc:sqlite:" + db()); var s = c.createStatement()) {
            s.executeUpdate("DROP TRIGGER fail_initial");
        }
        a.createDraft("a", GOOD, "ops", "retry");
        assertEquals(1L, app(T).read("a", "reader").version());
    }

    @Test
    void authorizationPrecedesExistenceVersionAndStorageAccess() {
        var seen = new ArrayList<CampaignAuthorization.Action>();
        var a = new PersistentCampaignAdministration(repo(), (actor,id,action) -> { seen.add(action); return false; },
                Clock.fixed(T, ZoneOffset.UTC), Set.of("registration.completed"));
        List<Runnable> operations = List.of(
                () -> a.createDraft("absent", GOOD, "blocked", "create"),
                () -> a.read("absent", "blocked"),
                () -> a.preview("absent", 99, "blocked"),
                () -> a.saveDraft("absent", GOOD, 99, "blocked", "save"),
                () -> a.publish("absent", 99, "blocked", "publish"),
                () -> a.pause("absent", 99, "blocked", "pause"),
                () -> a.resume("absent", 99, "blocked", "resume"),
                () -> a.end("absent", 99, "blocked", "end"));
        for (Runnable op : operations) {
            assertEquals("FORBIDDEN", assertThrows(CampaignException.class, op::run).code());
        }
        assertEquals(List.of(SAVE_DRAFT, READ, PREVIEW, SAVE_DRAFT, PUBLISH, PAUSE, RESUME, END), seen);
        assertTrue(repo().find("absent").isEmpty());
        assertEquals("CAMPAIGN_NOT_FOUND", assertThrows(CampaignException.class, () -> app(T).read("absent", "ops")).code());
    }

    @Test
    void fullLifecycleThroughServiceAndReopenedHistory() {
        app(T).createDraft("a", GOOD, "ops", "create");
        var proposed = app(T).preview("a", 1, "reader");
        assertTrue(proposed.valid());
        assertEquals(1L, app(T).read("a", "reader").version());
        var first = app(T).publish("a", 1, "ops", "release");
        app(T.plusSeconds(1)).pause("a", 2, "ops", "pause");
        var updated = new CampaignConfig("registration.completed", 200L, 0, T, T.plusSeconds(60));
        app(T.plusSeconds(2)).saveDraft("a", updated, 3, "ops", "edit");
        assertEquals(Campaign.Status.PAUSED, app(T.plusSeconds(2)).preview("a", 4, "reader").proposedStatus());
        var second = app(T.plusSeconds(3)).publish("a", 4, "ops", "new version");
        app(T.plusSeconds(4)).resume("a", 5, "ops", "resume");
        app(T.plusSeconds(5)).end("a", 6, "ops", "end");
        var view = app(T.plusSeconds(5)).read("a", "reader");
        assertEquals(7L, view.version());
        assertEquals(Campaign.Status.ENDED, view.status());
        assertEquals(List.of(first, second), view.revisions());
        assertTrue(view.draft().isEmpty());
        assertEquals(7, view.operations().size());
        assertThrows(UnsupportedOperationException.class, () -> view.revisions().clear());
        assertThrows(UnsupportedOperationException.class, () -> view.operations().clear());
        assertEquals("CAMPAIGN_ENDED", assertThrows(CampaignException.class,
                () -> app(T.plusSeconds(6)).resume("a", 7, "ops", "late")).code());
    }

    @Test
    void previewCannotReserveVersionAndUnknownEventCannotPublish() {
        var a = app(T);
        a.createDraft("a", GOOD, "ops", "create");
        var preview = a.preview("a", 1, "reader");
        assertEquals("FORBIDDEN", assertThrows(CampaignException.class,
                () -> a.publish("a", 1, "reader", "release")).code());
        a.saveDraft("a", new CampaignConfig("unknown", 100L, 0, T, T.plusSeconds(60)), 1, "ops", "edit");
        assertEquals("VERSION_CONFLICT", assertThrows(CampaignException.class,
                () -> a.publish("a", preview.currentVersion(), "ops", "stale")).code());
        assertEquals(List.of("UNKNOWN_EVENT_TYPE"), a.preview("a", 2, "reader").problems());
        assertEquals("UNKNOWN_EVENT_TYPE", assertThrows(CampaignException.class,
                () -> a.publish("a", 2, "ops", "unknown")).code());
        assertEquals(2L, app(T).read("a", "reader").version());
        assertTrue(app(T).read("a", "reader").revisions().isEmpty());
    }

    @Test
    void competingInitialDraftsDoNotOverwrite() throws Exception {
        var first = app(T);
        var second = app(T);
        var ready = new CountDownLatch(2);
        var go = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var futures = List.of(first, second).stream().map(a -> executor.submit(() -> {
                ready.countDown();
                if (!go.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("start timeout");
                }
                try {
                    a.createDraft("a", GOOD, "ops", "create");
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
            var results = new ArrayList<String>();
            for (var future : futures) {
                results.add(future.get(15, TimeUnit.SECONDS));
            }
            assertEquals(List.of("CAMPAIGN_EXISTS", "COMMITTED"), results.stream().sorted().toList());
        }
        assertEquals(1L, app(T).read("a", "reader").version());
        assertEquals(1, app(T).read("a", "reader").operations().size());
    }

    @Test
    void policyEvaluatedOncePerOperationAndReadSeparateFromPreview() {
        var seen = new ArrayList<CampaignAuthorization.Action>();
        var a = new PersistentCampaignAdministration(repo(), (actor,id,action) -> { seen.add(action); return action != READ; },
                Clock.fixed(T, ZoneOffset.UTC), Set.of("registration.completed"));
        a.createDraft("a", GOOD, "ops", "create");
        assertTrue(a.preview("a", 1, "ops").valid());
        assertEquals("FORBIDDEN", assertThrows(CampaignException.class, () -> a.read("a", "ops")).code());
        a.publish("a", 1, "ops", "publish");
        assertEquals(List.of(SAVE_DRAFT, PREVIEW, READ, PUBLISH), seen);
    }
}
