package io.github.valuetodays.points.marketing.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Activity publication aggregate. The operating clock is supplied by the caller;
 * application authorization and durable concurrency belong outside this aggregate.
 */
public final class Campaign {
    public enum Status { DRAFT, SCHEDULED, ACTIVE, PAUSED, ENDED }

    private final String id;
    private final List<CampaignRevision> revisions = new ArrayList<>();
    private CampaignConfig draft;
    private long version;
    private Instant lastChange;

    public Campaign(String id) {
        if (id == null || id.isBlank()) {
            throw new CampaignException("INVALID_ID");
        }
        this.id = id;
    }

    public String id() {
        return id;
    }

    public long version() {
        return version;
    }

    public void saveDraft(CampaignConfig config, long expectedVersion, Instant at) {
        verifyChange(expectedVersion, at);
        if (config == null) {
            throw new CampaignException("INVALID_CONFIG");
        }
        long next = Math.addExact(version, 1);
        draft = config;
        lastChange = at;
        version = next;
    }

    public CampaignRevision publish(long expectedVersion, Instant at, String operator, String reason) {
        verifyChange(expectedVersion, at);
        if (operator == null || operator.isBlank() || reason == null || reason.isBlank()) {
            throw new CampaignException("INVALID_AUDIT");
        }
        validateDraft(at);
        long next = Math.addExact(version, 1);
        var revision = new CampaignRevision((long) revisions.size() + 1, draft, at, operator, reason);
        revisions.add(revision);
        draft = null;
        lastChange = at;
        version = next;
        return revision;
    }

    public void pause(long expectedVersion, Instant at, String operator, String reason) {
        throw new UnsupportedOperationException("MKT-01B1 RED");
    }

    public void resume(long expectedVersion, Instant at, String operator, String reason) {
        throw new UnsupportedOperationException("MKT-01B1 RED");
    }

    public void end(long expectedVersion, Instant at, String operator, String reason) {
        throw new UnsupportedOperationException("MKT-01B1 RED");
    }

    public List<CampaignOperation> operations() {
        throw new UnsupportedOperationException("MKT-01B1 RED");
    }

    public List<CampaignRevision> revisions() {
        return List.copyOf(revisions);
    }

    public Optional<CampaignRevision> revisionAt(Instant at) {
        verifyInstant(at);
        for (int i = revisions.size() - 1; i >= 0; i--) {
            var revision = revisions.get(i);
            if (!at.isBefore(revision.publishedAt())) {
                return Optional.of(revision);
            }
        }
        return Optional.empty();
    }

    public Status statusAt(Instant at) {
        var revision = revisionAt(at);
        if (revision.isEmpty()) {
            return Status.DRAFT;
        }
        var config = revision.orElseThrow().config();
        if (at.isBefore(config.startsAt())) {
            return Status.SCHEDULED;
        }
        if (!at.isBefore(config.endsAt())) {
            return Status.ENDED;
        }
        return Status.ACTIVE;
    }

    private void verifyChange(long expectedVersion, Instant at) {
        if (version != expectedVersion) {
            throw new CampaignException("VERSION_CONFLICT");
        }
        verifyInstant(at);
        if (lastChange != null && at.isBefore(lastChange)) {
            throw new CampaignException("TIME_REGRESSION");
        }
        if (statusAt(at) == Status.ENDED) {
            throw new CampaignException("CAMPAIGN_ENDED");
        }
    }

    private void validateDraft(Instant at) {
        if (draft == null || draft.eventType() == null || draft.eventType().isBlank()
                || draft.fixedRewardUnits() == null || draft.fixedRewardUnits() <= 0
                || draft.scale() < 0 || draft.scale() > 18
                || !validInstant(draft.startsAt()) || !validInstant(draft.endsAt())
                || !draft.startsAt().isBefore(draft.endsAt()) || !at.isBefore(draft.endsAt())) {
            throw new CampaignException("INVALID_CONFIG");
        }
    }

    private static void verifyInstant(Instant at) {
        if (!validInstant(at)) {
            throw new CampaignException("INVALID_TIME");
        }
    }

    private static boolean validInstant(Instant at) {
        if (at == null || at.getNano() % 1_000 != 0) {
            return false;
        }
        try {
            Math.addExact(Math.multiplyExact(at.getEpochSecond(), 1_000_000L), at.getNano() / 1_000);
            return true;
        } catch (ArithmeticException ex) {
            return false;
        }
    }
}
