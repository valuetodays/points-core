package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.CampaignException;
import java.util.Objects;

/** Authorized, read-only campaign statistics for the latest committed publication. */
public final class PersistentCampaignRewardQuery {
    @FunctionalInterface
    public interface Repository {
        CampaignRewardSummary campaignRewardSummary(String campaignId);
    }

    private final Repository repository;
    private final CampaignAuthorization authorization;

    public PersistentCampaignRewardQuery(Repository repository,CampaignAuthorization authorization) {
        this.repository=Objects.requireNonNull(repository);
        this.authorization=Objects.requireNonNull(authorization);
    }

    public CampaignRewardSummary read(String campaignId,String actor) {
        if (actor==null || actor.isBlank() || !authorization.allowed(actor,campaignId,CampaignAuthorization.Action.READ)) {
            throw new CampaignException("FORBIDDEN");
        }
        return repository.campaignRewardSummary(campaignId);
    }
}
