package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.Campaign;
import io.github.valuetodays.points.marketing.domain.CampaignConfig;
import io.github.valuetodays.points.marketing.domain.CampaignException;
import io.github.valuetodays.points.marketing.domain.CampaignRevision;
import io.github.valuetodays.points.marketing.domain.PublicationPreview;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import io.github.valuetodays.points.marketing.domain.EventSchema;

import java.util.Collection;
import io.github.valuetodays.points.marketing.domain.PaymentFactBinding;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
    private record SchemaKey(String eventType, int version) {}
    private final Map<SchemaKey,EventSchema> schemas;
    private final Map<SchemaKey,PaymentFactBinding> paymentBindings;

    public CampaignAdministration(CampaignAuthorization authorization, Clock clock, Set<String> registeredEvents) {
        this(authorization, clock, registeredEvents, List.of());
    }

    public CampaignAdministration(CampaignAuthorization authorization, Clock clock, Set<String> registeredEvents,
                                  Collection<EventSchema> schemas) {
        this(authorization,clock,registeredEvents,schemas,List.of());
    }

    public CampaignAdministration(CampaignAuthorization authorization, Clock clock, Set<String> registeredEvents,
                                  Collection<EventSchema> schemas, Collection<PaymentFactBinding> paymentBindings) {
        this.authorization = Objects.requireNonNull(authorization);
        this.clock = Objects.requireNonNull(clock);
        this.registeredEvents = Set.copyOf(registeredEvents);
        var index = new HashMap<SchemaKey,EventSchema>();
        for (var schema : schemas) {
            if (schema == null || schema.eventType() == null || schema.eventType().isBlank()
                    || schema.version() <= 0 || schema.factDomain() == null || schema.factDomain().isBlank()
                    || schema.fields().entrySet().stream().anyMatch(e -> e.getKey().isBlank() || e.getValue().kind() == null)) {
                throw new CampaignException("INVALID_EVENT_SCHEMA");
            }
            if (index.putIfAbsent(new SchemaKey(schema.eventType(),schema.version()),schema) != null) {
                throw new CampaignException("DUPLICATE_EVENT_SCHEMA");
            }
        }
        this.schemas = Map.copyOf(index);
        var bindings=new HashMap<SchemaKey,PaymentFactBinding>();
        for (var binding:paymentBindings) {
            if (binding==null) {
                throw new CampaignException("INVALID_PAYMENT_BINDING");
            }
            var key=new SchemaKey(binding.schema().eventType(),binding.schema().version());
            if (!binding.schema().equals(index.get(key)) || !registeredEvents.contains(binding.schema().eventType())) {
                throw new CampaignException("INVALID_PAYMENT_BINDING");
            }
            if (bindings.putIfAbsent(key,binding)!=null) {
                throw new CampaignException("DUPLICATE_PAYMENT_BINDING");
            }
        }
        this.paymentBindings=Map.copyOf(bindings);
    }

    public void saveDraft(Campaign campaign, CampaignConfig config, long expectedVersion, String actor, String reason) {
        requireAllowed(campaign.id(), actor, SAVE_DRAFT);
        saveDraftAuthorized(campaign, config, expectedVersion, actor, reason);
    }

    void saveDraftAuthorized(Campaign campaign, CampaignConfig config, long expectedVersion, String actor, String reason) {
        campaign.saveDraft(config, expectedVersion, now(), actor, reason);
    }

    public PublicationPreview preview(Campaign campaign, long expectedVersion, String actor) {
        requireAllowed(campaign.id(), actor, PREVIEW);
        return previewAuthorized(campaign, expectedVersion);
    }

    PublicationPreview previewAuthorized(Campaign campaign, long expectedVersion) {
        return previewAt(campaign, expectedVersion, now());
    }

    public CampaignRevision publish(Campaign campaign, long expectedVersion, String actor, String reason) {
        requireAllowed(campaign.id(), actor, PUBLISH);
        return publishAuthorized(campaign, expectedVersion, actor, reason);
    }

    CampaignRevision publishAuthorized(Campaign campaign, long expectedVersion, String actor, String reason) {
        Instant at = now();
        var preview = previewAt(campaign, expectedVersion, at);
        for (String code : List.of("UNKNOWN_EVENT_TYPE","UNKNOWN_RULE_SCHEMA","RULE_SCHEMA_MISMATCH","UNKNOWN_PAYMENT_BINDING","PAYMENT_BINDING_MISMATCH")) {
            if (preview.problems().contains(code)) {
                throw new CampaignException(code);
            }
        }
        // The aggregate revalidates all structural invariants and the operation version.
        return campaign.publish(expectedVersion, at, actor, reason);
    }

    public void pause(Campaign campaign, long expectedVersion, String actor, String reason) {
        requireAllowed(campaign.id(), actor, PAUSE);
        pauseAuthorized(campaign, expectedVersion, actor, reason);
    }

    void pauseAuthorized(Campaign campaign, long expectedVersion, String actor, String reason) {
        campaign.pause(expectedVersion, now(), actor, reason);
    }

    public void resume(Campaign campaign, long expectedVersion, String actor, String reason) {
        requireAllowed(campaign.id(), actor, RESUME);
        resumeAuthorized(campaign, expectedVersion, actor, reason);
    }

    void resumeAuthorized(Campaign campaign, long expectedVersion, String actor, String reason) {
        campaign.resume(expectedVersion, now(), actor, reason);
    }

    public void end(Campaign campaign, long expectedVersion, String actor, String reason) {
        requireAllowed(campaign.id(), actor, END);
        endAuthorized(campaign, expectedVersion, actor, reason);
    }

    void endAuthorized(Campaign campaign, long expectedVersion, String actor, String reason) {
        campaign.end(expectedVersion, now(), actor, reason);
    }

    private PublicationPreview previewAt(Campaign campaign, long expectedVersion, Instant at) {
        var preview = campaign.previewPublication(expectedVersion, at);
        if (!preview.valid()) {
            return preview;
        }
        if (!registeredEvents.contains(preview.draft().eventType())) {
            return reject(preview,"UNKNOWN_EVENT_TYPE");
        }
        var schema = preview.draft().ruleSchema();
        if (schema != null) {
            var registered = schemas.get(new SchemaKey(schema.eventType(),schema.version()));
            if (registered == null) {
                return reject(preview,"UNKNOWN_RULE_SCHEMA");
            }
            if (!registered.equals(schema)) {
                return reject(preview,"RULE_SCHEMA_MISMATCH");
            }
        }
        var binding=preview.draft().paymentBinding();
        if (binding!=null) {
            var key=new SchemaKey(binding.schema().eventType(),binding.schema().version());
            var registered=paymentBindings.get(key);
            if (registered==null) {
                return reject(preview,"UNKNOWN_PAYMENT_BINDING");
            }
            if (!registered.equals(binding)) {
                return reject(preview,"PAYMENT_BINDING_MISMATCH");
            }
        }
        return preview;
    }

    private static PublicationPreview reject(PublicationPreview preview, String code) {
        return new PublicationPreview(preview.currentVersion(), preview.nextRevision(), preview.at(),
                preview.draft(), null, List.of(code));
    }

    void requireAllowed(String campaignId, String actor, CampaignAuthorization.Action action) {
        if (actor == null || actor.isBlank() || !authorization.allowed(actor, campaignId, action)) {
            throw new CampaignException("FORBIDDEN");
        }
    }

    CampaignView readAuthorized(Campaign campaign) {
        Instant at = now();
        return new CampaignView(campaign.id(), campaign.version(), at, campaign.statusAt(at),
                campaign.draft(), campaign.revisions(), campaign.operations());
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
