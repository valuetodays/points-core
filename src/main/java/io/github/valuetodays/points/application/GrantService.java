package io.github.valuetodays.points.application;

import io.github.valuetodays.points.application.port.GrantStore;
import io.github.valuetodays.points.domain.*;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Unified grant entry point; rules do not depend on caller's business type. */
public final class GrantService {
    private final GrantStore store;
    private final Clock clock;

    public GrantService(GrantStore store, Clock clock) {
        this.store = Objects.requireNonNull(store);
        this.clock = Objects.requireNonNull(clock);
    }

    public GrantReceipt grant(GrantRequest request) {
        throw new UnsupportedOperationException("RED: grant not implemented");
    }

    public Quantity balance(String accountId) {
        return store.read(tx -> tx.balance(requiredAccount(tx, accountId)));
    }

    public List<AssetBatch> assets(String accountId) {
        return store.read(tx -> {
            requiredAccount(tx, accountId);
            return tx.assets(accountId);
        });
    }

    public Optional<GrantReceipt> findGrant(String caller, String requestId) {
        return store.read(tx -> tx.grant(caller, requestId));
    }

    private PointsAccount requiredAccount(GrantStore.Read tx, String id) {
        return tx.account(id).orElseThrow(() -> new DomainException("ACCOUNT_NOT_FOUND"));
    }
}
