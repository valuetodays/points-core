package io.github.valuetodays.points.marketing.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static io.github.valuetodays.points.marketing.domain.Campaign.Status.*;
import static io.github.valuetodays.points.marketing.domain.CampaignOperation.Type.*;

class CampaignLifecycleTest {
    private static final Instant T = Instant.parse("2026-01-01T00:00:00Z");
    private static final CampaignConfig CONFIG = new CampaignConfig("registration.completed", 100L, 0, T, T.plusSeconds(100));

    private Campaign published(CampaignConfig config) {
        var campaign = new Campaign("registration");
        campaign.saveDraft(config, 0, T);
        campaign.publish(1, T, "publisher", "release");
        return campaign;
    }

    @Test
    void pauseAndResumePreserveHistoricalEligibility() {
        var campaign = published(CONFIG);
        campaign.pause(2, T.plusSeconds(10), "ops", "incident");
        campaign.resume(3, T.plusSeconds(20), "ops", "resolved");
        assertEquals(ACTIVE, campaign.statusAt(T.plusSeconds(9)));
        assertEquals(PAUSED, campaign.statusAt(T.plusSeconds(10)));
        assertEquals(PAUSED, campaign.statusAt(T.plusSeconds(19)));
        assertEquals(ACTIVE, campaign.statusAt(T.plusSeconds(20)));
        assertEquals(1L, campaign.revisionAt(T.plusSeconds(15)).orElseThrow().number());
        assertEquals(4L, campaign.version());
    }

    @Test
    void scheduledPauseAndResumeDoNotAdvanceStart() {
        var campaign = published(new CampaignConfig("registration.completed", 100L, 0, T.plusSeconds(30), T.plusSeconds(100)));
        campaign.pause(2, T.plusSeconds(5), "ops", "pause before start");
        assertEquals(PAUSED, campaign.statusAt(T.plusSeconds(5)));
        campaign.resume(3, T.plusSeconds(10), "ops", "resume before start");
        assertEquals(SCHEDULED, campaign.statusAt(T.plusSeconds(10)));
        assertEquals(ACTIVE, campaign.statusAt(T.plusSeconds(30)));
    }

    @Test
    void explicitEndIsTerminalEvenWithUnpublishedDraft() {
        var campaign = published(CONFIG);
        campaign.saveDraft(CONFIG, 2, T.plusSeconds(1));
        campaign.pause(3, T.plusSeconds(2), "ops", "pause");
        campaign.end(4, T.plusSeconds(3), "ops", "stop");
        assertEquals(PAUSED, campaign.statusAt(T.plusSeconds(2)));
        assertEquals(ENDED, campaign.statusAt(T.plusSeconds(3)));
        assertEquals("CAMPAIGN_ENDED", assertThrows(CampaignException.class,
                () -> campaign.resume(5, T.plusSeconds(4), "ops", "retry")).code());
        assertEquals("CAMPAIGN_ENDED", assertThrows(CampaignException.class,
                () -> campaign.publish(5, T.plusSeconds(4), "ops", "retry")).code());
        assertEquals("CAMPAIGN_ENDED", assertThrows(CampaignException.class,
                () -> campaign.saveDraft(CONFIG, 5, T.plusSeconds(4))).code());
        assertEquals(5L, campaign.version());
        assertEquals(1, campaign.revisions().size());
    }

    @Test
    void naturalEndOverridesPause() {
        var campaign = published(CONFIG);
        campaign.pause(2, T.plusSeconds(10), "ops", "stop temporarily");
        assertEquals(PAUSED, campaign.statusAt(T.plusSeconds(99)));
        assertEquals(ENDED, campaign.statusAt(T.plusSeconds(100)));
        assertEquals("CAMPAIGN_ENDED", assertThrows(CampaignException.class,
                () -> campaign.resume(3, T.plusSeconds(100), "ops", "late")).code());
        assertEquals(3L, campaign.version());
    }

    @Test
    void newPublicationDoesNotImplicitlyResume() {
        var campaign = published(CONFIG);
        campaign.pause(2, T.plusSeconds(10), "ops", "pause");
        var next = new CampaignConfig("registration.completed", 200L, 0, T, T.plusSeconds(150));
        campaign.saveDraft(next, 3, T.plusSeconds(11));
        campaign.publish(4, T.plusSeconds(12), "publisher", "new revision");
        assertEquals(PAUSED, campaign.statusAt(T.plusSeconds(12)));
        assertEquals(1L, campaign.revisionAt(T.plusSeconds(11)).orElseThrow().number());
        assertEquals(2L, campaign.revisionAt(T.plusSeconds(12)).orElseThrow().number());
        campaign.resume(5, T.plusSeconds(13), "ops", "resume");
        assertEquals(ACTIVE, campaign.statusAt(T.plusSeconds(13)));
    }

    @Test
    void invalidTransitionsAndStaleOperationsAreAtomic() {
        var draft = new Campaign("draft");
        draft.saveDraft(CONFIG, 0, T);
        assertEquals("INVALID_TRANSITION", assertThrows(CampaignException.class,
                () -> draft.pause(1, T, "ops", "not published")).code());
        assertEquals("INVALID_TRANSITION", assertThrows(CampaignException.class,
                () -> draft.end(1, T, "ops", "not published")).code());
        assertEquals(1L, draft.version());
        assertTrue(draft.operations().isEmpty());
        var campaign = published(CONFIG);
        assertEquals("INVALID_TRANSITION", assertThrows(CampaignException.class,
                () -> campaign.resume(2, T, "ops", "not paused")).code());
        campaign.pause(2, T.plusSeconds(10), "ops", "pause");
        assertEquals("VERSION_CONFLICT", assertThrows(CampaignException.class,
                () -> campaign.resume(2, T.plusSeconds(11), "ops", "stale")).code());
        assertEquals("TIME_REGRESSION", assertThrows(CampaignException.class,
                () -> campaign.resume(3, T.plusSeconds(9), "ops", "past")).code());
        assertEquals("INVALID_TRANSITION", assertThrows(CampaignException.class,
                () -> campaign.pause(3, T.plusSeconds(11), "ops", "duplicate")).code());
        assertEquals(3L, campaign.version());
        assertEquals(2, campaign.operations().size());
    }

    @Test
    void operationAuditIsOrderedImmutableAndRequiresIdentityAndReason() {
        var campaign = published(CONFIG);
        assertEquals("INVALID_AUDIT", assertThrows(CampaignException.class,
                () -> campaign.pause(2, T, " ", "missing principal")).code());
        campaign.pause(2, T, "ops", "incident");
        assertEquals("INVALID_AUDIT", assertThrows(CampaignException.class,
                () -> campaign.resume(3, T, "ops", null)).code());
        campaign.resume(3, T, "supervisor", "resolved");
        campaign.end(4, T, "supervisor", "end");
        assertEquals(ENDED, campaign.statusAt(T));
        assertEquals(List.of(
                new CampaignOperation(PUBLISH, 2, 1, T, "publisher", "release"),
                new CampaignOperation(PAUSE, 3, 1, T, "ops", "incident"),
                new CampaignOperation(RESUME, 4, 1, T, "supervisor", "resolved"),
                new CampaignOperation(END, 5, 1, T, "supervisor", "end")), campaign.operations());
        assertThrows(UnsupportedOperationException.class, () -> campaign.operations().clear());
    }

    @Test
    void activeCampaignCanEndDirectly() {
        var campaign = published(CONFIG);
        campaign.end(2, T.plusSeconds(1), "ops", "stop");
        assertEquals(ACTIVE, campaign.statusAt(T));
        assertEquals(ENDED, campaign.statusAt(T.plusSeconds(1)));
        assertEquals("CAMPAIGN_ENDED", assertThrows(CampaignException.class,
                () -> campaign.pause(3, T.plusSeconds(2), "ops", "late")).code());
    }
}
