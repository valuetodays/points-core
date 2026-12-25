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
    private final List<CampaignOperation> operations = new ArrayList<>();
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

    public void saveDraft(CampaignConfig config, long expectedVersion, Instant at, String operator, String reason) {
        throw new UnsupportedOperationException("MKT-01B2 RED");
    }

    public PublicationPreview previewPublication(long expectedVersion, Instant at) {
        throw new UnsupportedOperationException("MKT-01B2 RED");
    }

    public CampaignRevision publish(long expectedVersion, Instant at, String operator, String reason) {
        verifyChange(expectedVersion, at);
        verifyAudit(operator, reason);
        validateDraft(at);
        long next = Math.addExact(version, 1);
        var revision = new CampaignRevision((long) revisions.size() + 1, draft, at, operator, reason);
        revisions.add(revision);
        operations.add(new CampaignOperation(CampaignOperation.Type.PUBLISH, next, revision.number(), at, operator, reason));
        draft = null;
        lastChange = at;
        version = next;
        return revision;
    }

    public void pause(long expectedVersion, Instant at, String operator, String reason) {
        transition(CampaignOperation.Type.PAUSE, expectedVersion, at, operator, reason);
    }

    public void resume(long expectedVersion, Instant at, String operator, String reason) {
        transition(CampaignOperation.Type.RESUME, expectedVersion, at, operator, reason);
    }

    public void end(long expectedVersion, Instant at, String operator, String reason) {
        transition(CampaignOperation.Type.END, expectedVersion, at, operator, reason);
    }

    public List<CampaignOperation> operations() {
        return List.copyOf(operations);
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
        if (!at.isBefore(config.endsAt())) {
            return Status.ENDED;
        }
        for (int i = operations.size() - 1; i >= 0; i--) {
            var operation = operations.get(i);
            if (at.isBefore(operation.at()) || operation.type() == CampaignOperation.Type.PUBLISH) {
                continue;
            }
            if (operation.type() == CampaignOperation.Type.END) {
                return Status.ENDED;
            }
            if (operation.type() == CampaignOperation.Type.PAUSE) {
                return Status.PAUSED;
            }
            break;
        }
        return at.isBefore(config.startsAt()) ? Status.SCHEDULED : Status.ACTIVE;
    }

    private void transition(CampaignOperation.Type action, long expectedVersion, Instant at,
                            String operator, String reason) {
        verifyChange(expectedVersion, at);
        verifyAudit(operator, reason);
        Status current = statusAt(at);
        boolean allowed = switch (action) {
            case PAUSE -> current == Status.ACTIVE || current == Status.SCHEDULED;
            case RESUME -> current == Status.PAUSED;
            case END -> current == Status.ACTIVE || current == Status.SCHEDULED || current == Status.PAUSED;
            case PUBLISH, SAVE_DRAFT -> false;
        };
        if (!allowed) {
            throw new CampaignException("INVALID_TRANSITION");
        }
        long next = Math.addExact(version, 1);
        long revision = revisionAt(at).orElseThrow().number();
        operations.add(new CampaignOperation(action, next, revision, at, operator, reason));
        lastChange = at;
        version = next;
    }

    private static void verifyAudit(String operator, String reason) {
        if (operator == null || operator.isBlank() || reason == null || reason.isBlank()) {
            throw new CampaignException("INVALID_AUDIT");
        }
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
