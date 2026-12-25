package io.github.valuetodays.points.marketing.domain;

import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CampaignPreviewTest {
    private static final Instant T = Instant.parse("2026-01-01T00:00:00Z");
    private static final CampaignConfig GOOD = new CampaignConfig("registration.completed", 100L, 0, T, T.plusSeconds(60));

    @Test
    void previewIsReadOnlyAndPredictsPublication() {
        var c = new Campaign("a");
        c.saveDraft(GOOD, 0, T);
        var preview = c.previewPublication(1, T);
        assertTrue(preview.valid());
        assertEquals(1L, preview.currentVersion());
        assertEquals(1L, preview.nextRevision());
        assertEquals(GOOD, preview.draft());
        assertEquals(Campaign.Status.ACTIVE, preview.proposedStatus());
        assertEquals(1L, c.version());
        assertEquals(Campaign.Status.DRAFT, c.statusAt(T));
        assertTrue(c.operations().isEmpty());
        var actual = c.publish(1, T, "operator", "release");
        assertEquals(preview.draft(), actual.config());
        assertEquals(preview.nextRevision(), actual.number());
        assertEquals(preview.proposedStatus(), c.statusAt(T));
    }

    @Test
    void previewReportsAllStructuralProblemsWithoutMutating() {
        var c = new Campaign("a");
        c.saveDraft(new CampaignConfig(null, 0L, 19, T, T), 0, T);
        var preview = c.previewPublication(1, T);
        assertFalse(preview.valid());
        assertEquals(List.of("EVENT_TYPE_REQUIRED", "REWARD_UNITS_INVALID", "SCALE_INVALID", "WINDOW_INVALID"), preview.problems());
        assertNull(preview.proposedStatus());
        assertThrows(UnsupportedOperationException.class, () -> preview.problems().clear());
        assertEquals("INVALID_CONFIG", assertThrows(CampaignException.class, () -> c.publish(1, T, "ops", "bad")).code());
        assertEquals(1L, c.version());
        assertTrue(c.revisions().isEmpty());
    }

    @Test
    void missingDraftAndExpiredWindowCannotPublish() {
        var c = new Campaign("a");
        assertEquals(List.of("MISSING_DRAFT"), c.previewPublication(0, T).problems());
        c.saveDraft(GOOD, 0, T);
        assertEquals(List.of("WINDOW_EXPIRED"), c.previewPublication(1, T.plusSeconds(60)).problems());
        assertEquals(1L, c.version());
    }

    @Test
    void previewDoesNotAllowStaleBackdatedOrEndedWrites() {
        var c = new Campaign("a");
        c.saveDraft(GOOD, 0, T);
        assertEquals(List.of("VERSION_CONFLICT"), c.previewPublication(0, T).problems());
        assertEquals(List.of("TIME_REGRESSION"), c.previewPublication(1, T.minusSeconds(1)).problems());
        assertEquals(List.of("INVALID_TIME"), c.previewPublication(1, T.plusNanos(1)).problems());
        c.publish(1, T, "ops", "release");
        assertEquals(List.of("CAMPAIGN_ENDED"), c.previewPublication(2, T.plusSeconds(60)).problems());
    }

    @Test
    void fixedScaleCannotChangeAcrossVersions() {
        var c = new Campaign("a");
        c.saveDraft(GOOD, 0, T);
        c.publish(1, T, "ops", "release");
        c.saveDraft(new CampaignConfig("registration.completed", 100L, 1, T, T.plusSeconds(60)), 2, T);
        assertEquals(List.of("SCALE_CHANGE"), c.previewPublication(3, T).problems());
        assertEquals("INVALID_CONFIG", assertThrows(CampaignException.class, () -> c.publish(3, T, "ops", "change scale")).code());
        assertEquals(1, c.revisions().size());
        assertEquals(3L, c.version());
    }

    @Test
    void newPreviewPreservesPauseAndAuditedDraftDoesNotResume() {
        var c = new Campaign("a");
        c.saveDraft(GOOD, 0, T, "editor", "draft");
        c.publish(1, T, "publisher", "release");
        c.pause(2, T.plusSeconds(1), "ops", "pause");
        c.saveDraft(GOOD, 3, T.plusSeconds(2), "editor", "update");
        assertEquals(Campaign.Status.PAUSED, c.statusAt(T.plusSeconds(2)));
        assertEquals(Campaign.Status.PAUSED, c.previewPublication(4, T.plusSeconds(2)).proposedStatus());
        assertEquals(new CampaignOperation(CampaignOperation.Type.SAVE_DRAFT, 1, 0, T, "editor", "draft"), c.operations().get(0));
        assertEquals(new CampaignOperation(CampaignOperation.Type.SAVE_DRAFT, 4, 1, T.plusSeconds(2), "editor", "update"), c.operations().get(3));
    }

    @Test
    void scheduledPreviewAndInvalidTimestamps() {
        var c = new Campaign("a");
        c.saveDraft(new CampaignConfig("registration.completed", 100L, 0, T.plusSeconds(2), T.plusSeconds(60)), 0, T);
        assertEquals(Campaign.Status.SCHEDULED, c.previewPublication(1, T).proposedStatus());
        c.saveDraft(new CampaignConfig("registration.completed", 100L, 0, T.plusNanos(1), null), 1, T);
        assertEquals(List.of("START_INVALID", "END_INVALID"), c.previewPublication(2, T).problems());
    }
}
