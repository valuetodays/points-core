package io.github.valuetodays.points.application;

import io.github.valuetodays.points.application.port.GrantStore;
import io.github.valuetodays.points.domain.*;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Unified account operations; rules do not depend on caller's business type. */
public final class GrantService {
    private final GrantStore store;
    private final Clock clock;
    private final DeductionPolicy policy;

    public GrantService(GrantStore store, Clock clock) {
        this(store, clock, DeductionPolicy.DEFAULT);
    }

    public GrantService(GrantStore store, Clock clock, DeductionPolicy policy) {
        this.store = Objects.requireNonNull(store);
        this.clock = Objects.requireNonNull(clock);
        this.policy = Objects.requireNonNull(policy);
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
            Instant now = now();
            var snapshot = summarize(account, tx.lifecycleAssets(account.id()), now);
            var available = snapshot.available();
            var outstanding = available.add(snapshot.pending());
            var batches = new ArrayList<AssetBatch>();
            var windows = new ArrayList<ValidityWindow>();
            for (var item : request.items()) {
                var batch = account.defineBatch(UUID.randomUUID().toString(), item.nature(), item.source(), item.quantity());
                var window = item.validity().resolve(now);
                // Reserve capacity for pending balances too, before any ledger write.
                outstanding = outstanding.add(batch.originalQuantity());
                if (window.stateAt(now) == AssetState.AVAILABLE) {
                    available = available.add(batch.originalQuantity());
                }
                batches.add(batch);
                windows.add(window);
            }
            var receipt = new GrantReceipt(UUID.randomUUID().toString(), request.caller(), request.requestId(),
                    account.id(), now, available, batches, windows);
            tx.append(receipt);
            return receipt;
        });
    }

    public Quantity balance(String accountId) {
        return snapshot(accountId).available();
    }

    public AccountSnapshot snapshot(String accountId) {
        return store.read(tx -> {
            var account = requiredAccount(tx, accountId);
            Instant now = now();
            return summarize(account, tx.lifecycleAssets(account.id()), now);
        });
    }

    private AccountSnapshot summarize(PointsAccount account, List<AssetView> assets, Instant now) {
        var available = new Quantity(0, account.scale());
        var pending = new Quantity(0, account.scale());
        var views = new ArrayList<AssetSnapshot>();
        for (var a : assets) {
            AssetState state = a.stateAt(now);
            if (state == AssetState.AVAILABLE) {
                available = available.add(a.batch().originalQuantity());
            } else if (state == AssetState.PENDING) {
                pending = pending.add(a.batch().originalQuantity());
            }
            views.add(new AssetSnapshot(a.batch(), a.window(), state, a.registeredAt()));
        }
        // Validate the aggregate outstanding limit, not the historical issued or expired total.
        available.add(pending);
        return new AccountSnapshot(account.id(), now, available, pending, views);
    }

    public List<AssetBatch> assets(String accountId) {
        return store.read(tx -> {
            requiredAccount(tx, accountId);
            return tx.lifecycleAssets(accountId).stream().map(AssetView::batch).toList();
        });
    }

    public Optional<GrantReceipt> findGrant(String caller, String requestId) {
        return store.read(tx -> tx.grant(caller, requestId));
    }

    public ExpirationReceipt expire(ExpirationRequest request) {
        Objects.requireNonNull(request);
        return store.write(tx -> {
            var prior = tx.expiration(request.caller(), request.requestId());
            if (prior.isPresent()) {
                var receipt = prior.get();
                if (!receipt.request().equals(request)) {
                    throw new DomainException("IDEMPOTENCY_CONFLICT");
                }
                return receipt;
            }
            var account = requiredAccount(tx, request.accountId());
            Instant now = now();
            var expired = tx.lifecycleAssets(account.id()).stream()
                    .filter(a -> a.registeredAt() == null && a.stateAt(now) == AssetState.EXPIRED)
                    .map(a -> new ExpiredBatch(a.batch().id(), a.batch().originalQuantity(),
                            a.window().intent().expiresAt())).toList();
            var receipt = new ExpirationReceipt(UUID.randomUUID().toString(), request, now, expired);
            tx.appendExpiration(receipt);
            return receipt;
        });
    }

    public Optional<ExpirationReceipt> findExpiration(String caller, String requestId) {
        return store.read(tx -> tx.expiration(caller, requestId));
    }

    public EligibleBalance eligibleBalance(String accountId, String purpose) {
        throw new UnsupportedOperationException("RED: eligible balance");
    }

    public ConsumptionReceipt consume(ConsumptionRequest request) {
        throw new UnsupportedOperationException("RED: consumption");
    }

    public Optional<ConsumptionReceipt> findConsumption(String caller, String requestId) {
        throw new UnsupportedOperationException("RED: consumption receipt");
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private PointsAccount requiredAccount(GrantStore.Read tx, String id) {
        return tx.account(id).orElseThrow(() -> new DomainException("ACCOUNT_NOT_FOUND"));
    }
}
