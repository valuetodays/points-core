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
        Objects.requireNonNull(request);
        return store.write(tx -> {
            var prior = tx.grant(request.caller(), request.requestId());
            if (prior.isPresent()) {
                var receipt = prior.get();
                if (!receipt.request().equals(request)) {
                    throw new DomainException("IDEMPOTENCY_CONFLICT");
                }
                return receipt;
            }
            var account = requiredAccount(tx, request.accountId());
            var total = tx.balance(account);
            var batches = new ArrayList<AssetBatch>();
            for (var item : request.items()) {
                var batch = account.defineBatch(UUID.randomUUID().toString(), item.nature(), item.source(), item.quantity());
                total = total.add(batch.originalQuantity());
                batches.add(batch);
            }
            var receipt = new GrantReceipt(UUID.randomUUID().toString(), request.caller(), request.requestId(),
                    account.id(), Instant.now(clock), total, batches);
            tx.append(receipt);
            return receipt;
        });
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

    public AccountSnapshot snapshot(String accountId) {
        throw new UnsupportedOperationException("RED: lifecycle snapshot");
    }

    public ExpirationReceipt expire(ExpirationRequest request) {
        throw new UnsupportedOperationException("RED: expiration");
    }

    public Optional<ExpirationReceipt> findExpiration(String caller, String requestId) {
        throw new UnsupportedOperationException("RED: expiration receipt");
    }

    private PointsAccount requiredAccount(GrantStore.Read tx, String id) {
        return tx.account(id).orElseThrow(() -> new DomainException("ACCOUNT_NOT_FOUND"));
    }
}
