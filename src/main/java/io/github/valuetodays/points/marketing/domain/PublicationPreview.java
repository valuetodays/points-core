package io.github.valuetodays.points.marketing.domain;

import java.time.Instant;
import java.util.List;

/** A read-only proposal, never a publication or reservation. */
public record PublicationPreview(long currentVersion, long nextRevision, Instant at,
                                 CampaignConfig draft, Campaign.Status proposedStatus,
                                 List<String> problems) {
    public PublicationPreview {
        problems = List.copyOf(problems);
    }

    public boolean valid() {
        return problems.isEmpty();
    }
}
