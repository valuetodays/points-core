package io.github.valuetodays.points.marketing.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public final class Campaign {
    public enum Status { DRAFT, SCHEDULED, ACTIVE, ENDED }

    public Campaign(String id) {}
    public long version() { throw new UnsupportedOperationException("MKT-01A RED"); }
    public void saveDraft(CampaignConfig config, long expectedVersion, Instant at) {
        throw new UnsupportedOperationException("MKT-01A RED");
    }
    public CampaignRevision publish(long expectedVersion, Instant at, String operator, String reason) {
        throw new UnsupportedOperationException("MKT-01A RED");
    }
    public List<CampaignRevision> revisions() { throw new UnsupportedOperationException("MKT-01A RED"); }
    public Optional<CampaignRevision> revisionAt(Instant at) { throw new UnsupportedOperationException("MKT-01A RED"); }
    public Status statusAt(Instant at) { throw new UnsupportedOperationException("MKT-01A RED"); }
}
