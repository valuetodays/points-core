package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.*;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static io.github.valuetodays.points.marketing.application.CampaignAuthorization.Action.*;

class CampaignAdministrationTest {
    private static final Instant T = Instant.parse("2026-01-01T00:00:00Z");
    private static final CampaignConfig GOOD = new CampaignConfig("registration.completed", 100L, 0, T, T.plusSeconds(60));
    private static CampaignAdministration service(CampaignAuthorization auth) {
        return new CampaignAdministration(auth, Clock.fixed(T.plusNanos(1234), ZoneOffset.UTC), Set.of("registration.completed"));
    }

    @Test
    void everyOperationDeniesBeforeMutationOrPreview() {
        var c = new Campaign("private");
        var actions = new java.util.ArrayList<CampaignAuthorization.Action>();
        var app = service((actor, id, action) -> { actions.add(action); return false; });
        List<Runnable> calls = List.of(
                () -> app.saveDraft(c, GOOD, 0, "outsider", "edit"),
                () -> app.preview(c, 0, "outsider"),
                () -> app.publish(c, 0, "outsider", "publish"),
                () -> app.pause(c, 0, "outsider", "pause"),
                () -> app.resume(c, 0, "outsider", "resume"),
                () -> app.end(c, 0, "outsider", "end"));
        for (var call : calls) {
            assertEquals("FORBIDDEN", assertThrows(CampaignException.class, call::run).code());
        }
        assertEquals(List.of(SAVE_DRAFT, PREVIEW, PUBLISH, PAUSE, RESUME, END), actions);
        assertEquals(0L, c.version());
        assertTrue(c.operations().isEmpty());
    }

    @Test
    void authorizedActorAndTrustedClockAreAudited() {
        var c = new Campaign("campaign-a");
        var app = service((actor, id, action) -> actor.equals("operator") && id.equals("campaign-a"));
        app.saveDraft(c, GOOD, 0, "operator", "edit");
        assertTrue(app.preview(c, 1, "operator").valid());
        var r = app.publish(c, 1, "operator", "release");
        app.pause(c, 2, "operator", "pause");
        app.resume(c, 3, "operator", "resume");
        app.end(c, 4, "operator", "end");
        assertEquals(T.plusNanos(1000), r.publishedAt());
        assertEquals(5L, c.version());
        assertEquals(5, c.operations().size());
        assertTrue(c.operations().stream().allMatch(o -> o.operator().equals("operator") && o.at().equals(T.plusNanos(1000))));
    }

    @Test
    void unknownEventCannotPublishEvenAfterValidDraftSave() {
        var c = new Campaign("a");
        var app = service((actor, id, action) -> true);
        app.saveDraft(c, new CampaignConfig("unregistered", 100L, 0, T, T.plusSeconds(60)), 0, "ops", "edit");
        assertEquals(List.of("UNKNOWN_EVENT_TYPE"), app.preview(c, 1, "ops").problems());
        assertEquals("UNKNOWN_EVENT_TYPE", assertThrows(CampaignException.class, () -> app.publish(c, 1, "ops", "release")).code());
        assertEquals(1L, c.version());
        assertTrue(c.revisions().isEmpty());
    }

    @Test
    void previewPermissionIsNotPublishPermissionAndPreviewBecomesStale() {
        var c = new Campaign("a");
        var read = service((actor, id, action) -> action == PREVIEW);
        var write = service((actor, id, action) -> action != PREVIEW);
        write.saveDraft(c, GOOD, 0, "writer", "edit");
        var proposed = read.preview(c, 1, "reader");
        assertTrue(proposed.valid());
        assertEquals("FORBIDDEN", assertThrows(CampaignException.class, () -> read.publish(c, 1, "reader", "release")).code());
        write.saveDraft(c, GOOD, 1, "writer", "refresh");
        assertEquals("VERSION_CONFLICT", assertThrows(CampaignException.class,
                () -> write.publish(c, proposed.currentVersion(), "writer", "stale")).code());
        assertEquals(1L, write.publish(c, 2, "writer", "release").number());
        assertEquals(3L, c.version());
    }

    @Test
    void missingIdentityAndAuditCannotMutate() {
        var c = new Campaign("a");
        var app = service((actor, id, action) -> true);
        assertEquals("FORBIDDEN", assertThrows(CampaignException.class, () -> app.saveDraft(c, GOOD, 0, " ", "edit")).code());
        assertEquals("INVALID_AUDIT", assertThrows(CampaignException.class, () -> app.saveDraft(c, GOOD, 0, "ops", null)).code());
        assertEquals(0L, c.version());
        assertTrue(c.operations().isEmpty());
    }

    @Test
    void eventCatalogIsDefensivelyCopied() {
        var c = new Campaign("a");
        var registry = new HashSet<>(Set.of("registration.completed"));
        var app = new CampaignAdministration((actor, id, action) -> true, Clock.fixed(T, ZoneOffset.UTC), registry);
        registry.clear();
        app.saveDraft(c, GOOD, 0, "ops", "edit");
        assertTrue(app.preview(c, 1, "ops").valid());
    }
}
