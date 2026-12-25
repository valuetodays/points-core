package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.application.GrantReceipt;
import io.github.valuetodays.points.application.GrantRequest;
import io.github.valuetodays.points.application.GrantService;
import io.github.valuetodays.points.marketing.domain.BusinessEvent;
import java.util.List;
import java.util.Objects;

/** Execute only a persisted reward; never accept a caller-composed grant request. */
public final class PersistentRewardFulfillment {
    private final RewardFulfillmentRepository repository;
    private final GrantService core;

    public PersistentRewardFulfillment(RewardFulfillmentRepository repository,GrantService core) {
        this.repository=Objects.requireNonNull(repository);
        this.core=Objects.requireNonNull(core);
    }

    public GrantReceipt fulfill(BusinessEvent.FactIdentity fact,String campaignId) {
        throw new UnsupportedOperationException("MKT-05A not implemented");
    }

    public static GrantRequest requestFor(RewardPlanner.Plan plan) {
        throw new UnsupportedOperationException("MKT-05A not implemented");
    }
}
