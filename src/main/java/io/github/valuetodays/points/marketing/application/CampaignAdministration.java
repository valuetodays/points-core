package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.Campaign;
import io.github.valuetodays.points.marketing.domain.CampaignConfig;
import io.github.valuetodays.points.marketing.domain.CampaignException;
import io.github.valuetodays.points.marketing.domain.CampaignRevision;
import io.github.valuetodays.points.marketing.domain.PublicationPreview;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static io.github.valuetodays.points.marketing.application.CampaignAuthorization.Action.*;

/**
 * Trusted application boundary. The adapter authenticates the actor and supplies a
 * loaded aggregate. Durable compare-and-swap belongs to the repository transaction.
 */
public final class CampaignAdministration {
    private final CampaignAuthorization authorization;
    private final Clock clock;
    private final Set<String> registeredEvents;

    public CampaignAdministration(CampaignAuthorization authorization, Clock clock, Set<String> registeredEvents) {
        this.authorization = Objects.requireNonNull(authorization);
        this.clock = Objects.requireNonNull(clock);
        this.registeredEvents = Set.copyOf(registeredEvents);
    }

    public void saveDraft(Campaign campaign, CampaignConfig config, long expectedVersion, String actor, String reason) {
        requireAllowed(campaign, actor, SAVE_DRAFT);
        campaign.saveDraft(config, expectedVersion, now(), actor, reason);
    }

    public PublicationPreview preview(Campaign campaign, long expectedVersion, String actor) {
        requireAllowed(campaign, actor, PREVIEW);
        return previewAt(campaign, expectedVersion, now());
    }

    public CampaignRevision publish(Campaign campaign, long expectedVersion, String actor, String reason) {
        requireAllowed(campaign, actor, PUBLISH);
        Instant at = now();
        var preview = previewAt(campaign, expectedVersion, at);
        if (preview.problems().contains("UNKNOWN_EVENT_TYPE")) {
            throw new CampaignException("UNKNOWN_EVENT_TYPE");
        }
        // The aggregate revalidates all structural invariants and the operation version.
        return campaign.publish(expectedVersion, at, actor, reason);
    }

    public void pause(Campaign campaign, long expectedVersion, String actor, String reason) {
        requireAllowed(campaign, actor, PAUSE);
        campaign.pause(expectedVersion, now(), actor, reason);
    }

    public void resume(Campaign campaign, long expectedVersion, String actor, String reason) {
        requireAllowed(campaign, actor, RESUME);
        campaign.resume(expectedVersion, now(), actor, reason);
    }

    public void end(Campaign campaign, long expectedVersion, String actor, String reason) {
        requireAllowed(campaign, actor, END);
        campaign.end(expectedVersion, now(), actor, reason);
    }

    private PublicationPreview previewAt(Campaign campaign, long expectedVersion, Instant at) {
        var preview = campaign.previewPublication(expectedVersion, at);
        if (preview.valid() && !registeredEvents.contains(preview.draft().eventType())) {
            return new PublicationPreview(preview.currentVersion(), preview.nextRevision(), preview.at(),
                    preview.draft(), null, List.of("UNKNOWN_EVENT_TYPE"));
        }
        return preview;
    }

    private void requireAllowed(Campaign campaign, String actor, CampaignAuthorization.Action action) {
        if (actor == null || actor.isBlank() || !authorization.allowed(actor, campaign.id(), action)) {
            throw new CampaignException("FORBIDDEN");
        }
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
