package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.Campaign;
import io.github.valuetodays.points.marketing.domain.CampaignConfig;
import io.github.valuetodays.points.marketing.domain.CampaignException;
import io.github.valuetodays.points.marketing.domain.CampaignRevision;
import io.github.valuetodays.points.marketing.domain.PublicationPreview;
import java.time.Clock;
import io.github.valuetodays.points.marketing.domain.EventSchema;
import java.util.Collection;
import io.github.valuetodays.points.marketing.domain.PaymentFactBinding;
import java.util.Objects;
import java.util.Set;

import static io.github.valuetodays.points.marketing.application.CampaignAuthorization.Action.*;

/**
 * Persistent, authorized application entry point. Authorization is evaluated once,
 * before existence/version lookup; the caller supplies an authenticated actor reference.
 */
public final class PersistentCampaignAdministration {
    private final CampaignRepository repository;
    private final CampaignAdministration administration;

    public PersistentCampaignAdministration(CampaignRepository repository, CampaignAuthorization authorization,
                                            Clock clock, Set<String> registeredEvents) {
        this.repository = Objects.requireNonNull(repository);
        this.administration = new CampaignAdministration(authorization, clock, registeredEvents);
    }

    public PersistentCampaignAdministration(CampaignRepository repository, CampaignAuthorization authorization,
                                            Clock clock, Set<String> registeredEvents,
                                            Collection<EventSchema> schemas) {
        this.repository = Objects.requireNonNull(repository);
        this.administration = new CampaignAdministration(authorization, clock, registeredEvents, schemas);
    }

    public PersistentCampaignAdministration(CampaignRepository repository, CampaignAuthorization authorization,
                                            Clock clock, Set<String> registeredEvents, Collection<EventSchema> schemas,
                                            Collection<PaymentFactBinding> paymentBindings) {
        this.repository=Objects.requireNonNull(repository);
        this.administration=new CampaignAdministration(authorization,clock,registeredEvents,schemas,paymentBindings);
    }

    public void createDraft(String id, CampaignConfig config, String actor, String reason) {
        administration.requireAllowed(id, actor, SAVE_DRAFT);
        repository.createWithOperation(id, campaign -> {
            administration.saveDraftAuthorized(campaign, config, 0, actor, reason);
            return null;
        });
    }

    public void saveDraft(String id, CampaignConfig config, long version, String actor, String reason) {
        administration.requireAllowed(id, actor, SAVE_DRAFT);
        repository.change(id, version, campaign -> {
            administration.saveDraftAuthorized(campaign, config, version, actor, reason);
            return null;
        });
    }

    public CampaignView read(String id, String actor) {
        administration.requireAllowed(id, actor, READ);
        return administration.readAuthorized(load(id));
    }

    public PublicationPreview preview(String id, long version, String actor) {
        administration.requireAllowed(id, actor, PREVIEW);
        return administration.previewAuthorized(load(id), version);
    }

    public CampaignRevision publish(String id, long version, String actor, String reason) {
        administration.requireAllowed(id, actor, PUBLISH);
        return repository.change(id, version,
                campaign -> administration.publishAuthorized(campaign, version, actor, reason));
    }

    public void pause(String id, long version, String actor, String reason) {
        administration.requireAllowed(id, actor, PAUSE);
        repository.change(id, version, campaign -> {
            administration.pauseAuthorized(campaign, version, actor, reason);
            return null;
        });
    }

    public void resume(String id, long version, String actor, String reason) {
        administration.requireAllowed(id, actor, RESUME);
        repository.change(id, version, campaign -> {
            administration.resumeAuthorized(campaign, version, actor, reason);
            return null;
        });
    }

    public void end(String id, long version, String actor, String reason) {
        administration.requireAllowed(id, actor, END);
        repository.change(id, version, campaign -> {
            administration.endAuthorized(campaign, version, actor, reason);
            return null;
        });
    }

    private Campaign load(String id) {
        return repository.find(id).orElseThrow(() -> new CampaignException("CAMPAIGN_NOT_FOUND"));
    }
}
