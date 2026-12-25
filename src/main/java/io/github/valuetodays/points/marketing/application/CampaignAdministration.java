package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.*;
import java.time.Clock;
import java.util.Set;

/** Operates on a trusted, loaded aggregate, not an untrusted request object. */
public final class CampaignAdministration {
    public CampaignAdministration(CampaignAuthorization authorization, Clock clock, Set<String> registeredEvents) {}
    public void saveDraft(Campaign campaign, CampaignConfig config, long expectedVersion, String actor, String reason) {
        throw new UnsupportedOperationException("MKT-01B2 RED");
    }
    public PublicationPreview preview(Campaign campaign, long expectedVersion, String actor) {
        throw new UnsupportedOperationException("MKT-01B2 RED");
    }
    public CampaignRevision publish(Campaign campaign, long expectedVersion, String actor, String reason) {
        throw new UnsupportedOperationException("MKT-01B2 RED");
    }
    public void pause(Campaign campaign, long expectedVersion, String actor, String reason) {
        throw new UnsupportedOperationException("MKT-01B2 RED");
    }
    public void resume(Campaign campaign, long expectedVersion, String actor, String reason) {
        throw new UnsupportedOperationException("MKT-01B2 RED");
    }
    public void end(Campaign campaign, long expectedVersion, String actor, String reason) {
        throw new UnsupportedOperationException("MKT-01B2 RED");
    }
}
