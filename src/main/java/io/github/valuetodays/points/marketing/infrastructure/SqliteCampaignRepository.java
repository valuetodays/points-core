package io.github.valuetodays.points.marketing.infrastructure;

import io.github.valuetodays.points.marketing.application.CampaignRepository;
import io.github.valuetodays.points.marketing.domain.Campaign;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Function;

public final class SqliteCampaignRepository implements CampaignRepository {
    public SqliteCampaignRepository(Path database) {}
    @Override
    public void create(String campaignId) {
        throw new UnsupportedOperationException("MKT-01C1 RED");
    }
    @Override
    public Optional<Campaign> find(String campaignId) {
        throw new UnsupportedOperationException("MKT-01C1 RED");
    }
    @Override
    public <T> T change(String campaignId, long expectedVersion, Function<Campaign, T> operation) {
        throw new UnsupportedOperationException("MKT-01C1 RED");
    }
}
