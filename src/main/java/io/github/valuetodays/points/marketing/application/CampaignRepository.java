package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.Campaign;

import java.util.Optional;
import java.util.function.Function;

/** Trusted storage port; the callback performs exactly one audited local operation. */
public interface CampaignRepository {
    void create(String campaignId);
    <T> T createWithOperation(String campaignId, Function<Campaign, T> operation);
    Optional<Campaign> find(String campaignId);
    <T> T change(String campaignId, long expectedVersion, Function<Campaign, T> operation);
}
