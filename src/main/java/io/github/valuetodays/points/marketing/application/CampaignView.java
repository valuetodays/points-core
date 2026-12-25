package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.Campaign;
import io.github.valuetodays.points.marketing.domain.CampaignConfig;
import io.github.valuetodays.points.marketing.domain.CampaignOperation;
import io.github.valuetodays.points.marketing.domain.CampaignRevision;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Immutable current projection and committed publication/audit history. */
public record CampaignView(String id, long version, Instant at, Campaign.Status status,
                           Optional<CampaignConfig> draft, List<CampaignRevision> revisions,
                           List<CampaignOperation> operations) {
    public CampaignView {
        revisions = List.copyOf(revisions);
        operations = List.copyOf(operations);
    }
}
