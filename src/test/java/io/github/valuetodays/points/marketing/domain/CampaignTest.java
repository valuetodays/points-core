package io.github.valuetodays.points.marketing.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CampaignTest {
    private static final Instant T = Instant.parse("2026-01-01T00:00:00Z");
    private static final CampaignConfig GOOD = new CampaignConfig("registration.completed", 100L, 0, T, T.plusSeconds(100));

    @Test
    void draftIsNotPublished() {
        var campaign = new Campaign("registration");
        campaign.saveDraft(GOOD, 0, T);
        assertEquals(Campaign.Status.DRAFT, campaign.statusAt(T));
        assertTrue(campaign.revisionAt(T).isEmpty());
        assertEquals(1L, campaign.version());
    }

    @Test
    void incompleteDraftCannotBePublishedAndFailureIsAtomic() {
        var campaign = new Campaign("registration");
        campaign.saveDraft(new CampaignConfig(null, null, 0, T, T.plusSeconds(100)), 0, T);
        assertEquals("INVALID_CONFIG", assertThrows(CampaignException.class,
                () -> campaign.publish(1, T, "operator-a", "start")).code());
        assertEquals(1L, campaign.version());
        assertTrue(campaign.revisions().isEmpty());
        assertEquals(Campaign.Status.DRAFT, campaign.statusAt(T));
        campaign.saveDraft(GOOD, 1, T);
        assertEquals(1L, campaign.publish(2, T, "operator-a", "corrected").number());
    }

    @Test
    void invalidWindowPrecisionAndQuantitiesCannotBePublished() {
        for (var config : List.of(
                new CampaignConfig("registration.completed", 0L, 0, T, T.plusSeconds(100)),
                new CampaignConfig("registration.completed", 10L, 19, T, T.plusSeconds(100)),
                new CampaignConfig("registration.completed", 10L, 0, T, T),
                new CampaignConfig("registration.completed", 10L, 0, T.plusNanos(1), T.plusSeconds(100)))) {
            var campaign = new Campaign("registration");
            campaign.saveDraft(config, 0, T);
            assertEquals("INVALID_CONFIG", assertThrows(CampaignException.class,
                    () -> campaign.publish(1, T, "operator-a", "start")).code());
            assertEquals(1L, campaign.version());
            assertTrue(campaign.revisions().isEmpty());
        }
    }

    @Test
    void publishedSnapshotIsUnaffectedByDraftAndLaterRevision() {
        var campaign = new Campaign("registration");
        campaign.saveDraft(GOOD, 0, T);
        var first = campaign.publish(1, T, "operator-a", "first release");
        var updated = new CampaignConfig("registration.completed", 200L, 0, T, T.plusSeconds(100));
        campaign.saveDraft(updated, 2, T.plusSeconds(10));
        assertEquals(first, campaign.revisionAt(T.plusSeconds(10)).orElseThrow());
        var second = campaign.publish(3, T.plusSeconds(20), "operator-b", "increase");
        assertEquals(1L, first.number());
        assertEquals(GOOD, first.config());
        assertEquals("first release", first.reason());
        assertEquals("operator-a", first.operator());
        assertEquals(2L, second.number());
        assertEquals(first, campaign.revisionAt(T.plusSeconds(19)).orElseThrow());
        assertEquals(second, campaign.revisionAt(T.plusSeconds(20)).orElseThrow());
        assertEquals(List.of(first, second), campaign.revisions());
        assertThrows(UnsupportedOperationException.class, () -> campaign.revisions().clear());
    }

    @Test
    void staleVersionCannotReplaceDraftOrPublish() {
        var campaign = new Campaign("registration");
        campaign.saveDraft(GOOD, 0, T);
        assertEquals("VERSION_CONFLICT", assertThrows(CampaignException.class,
                () -> campaign.saveDraft(GOOD, 0, T)).code());
        assertEquals("VERSION_CONFLICT", assertThrows(CampaignException.class,
                () -> campaign.publish(0, T, "operator-a", "stale")).code());
        assertEquals(1L, campaign.version());
        assertTrue(campaign.revisions().isEmpty());
        assertEquals(GOOD, campaign.publish(1, T, "operator-a", "valid").config());
    }

    @Test
    void noBackdatedPublicationAndNoResurrectionAfterEnd() {
        var campaign = new Campaign("registration");
        campaign.saveDraft(GOOD, 0, T);
        campaign.publish(1, T, "operator-a", "first");
        campaign.saveDraft(GOOD, 2, T.plusSeconds(20));
        assertEquals("TIME_REGRESSION", assertThrows(CampaignException.class,
                () -> campaign.publish(3, T.plusSeconds(19), "operator-b", "backdate")).code());
        assertEquals("CAMPAIGN_ENDED", assertThrows(CampaignException.class,
                () -> campaign.publish(3, T.plusSeconds(100), "operator-b", "resurrect")).code());
        assertEquals(3L, campaign.version());
        assertEquals(1, campaign.revisions().size());
        assertEquals(Campaign.Status.ENDED, campaign.statusAt(T.plusSeconds(100)));
    }

    @Test
    void publicationRequiresOperatorAndReason() {
        var campaign = new Campaign("registration");
        campaign.saveDraft(GOOD, 0, T);
        assertEquals("INVALID_AUDIT", assertThrows(CampaignException.class,
                () -> campaign.publish(1, T, "", "start")).code());
        assertEquals("INVALID_AUDIT", assertThrows(CampaignException.class,
                () -> campaign.publish(1, T, "operator-a", " ")).code());
        assertEquals(1L, campaign.version());
        assertTrue(campaign.revisions().isEmpty());
    }
}
