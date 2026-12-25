package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.CampaignConfig;
import io.github.valuetodays.points.marketing.domain.CampaignRevision;
import io.github.valuetodays.points.marketing.domain.PublicationPreview;
import java.time.Clock;
import java.util.Set;

public final class PersistentCampaignAdministration {
    public PersistentCampaignAdministration(CampaignRepository repository, CampaignAuthorization authorization,
                                            Clock clock, Set<String> registeredEvents) {}
    public void createDraft(String id, CampaignConfig config, String actor, String reason) {
        throw new UnsupportedOperationException("MKT-01C2 RED");
    }
    public void saveDraft(String id, CampaignConfig config, long version, String actor, String reason) {
        throw new UnsupportedOperationException("MKT-01C2 RED");
    }
    public CampaignView read(String id, String actor) {
        throw new UnsupportedOperationException("MKT-01C2 RED");
    }
    public PublicationPreview preview(String id, long version, String actor) {
        throw new UnsupportedOperationException("MKT-01C2 RED");
    }
    public CampaignRevision publish(String id, long version, String actor, String reason) {
        throw new UnsupportedOperationException("MKT-01C2 RED");
    }
    public void pause(String id, long version, String actor, String reason) {
        throw new UnsupportedOperationException("MKT-01C2 RED");
    }
    public void resume(String id, long version, String actor, String reason) {
        throw new UnsupportedOperationException("MKT-01C2 RED");
    }
    public void end(String id, long version, String actor, String reason) {
        throw new UnsupportedOperationException("MKT-01C2 RED");
    }
}
