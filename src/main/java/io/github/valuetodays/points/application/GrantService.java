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
            var scopes = new ArrayList<UsageScope>();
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
                scopes.add(item.scope());
            }
            var receipt = new GrantReceipt(UUID.randomUUID().toString(), request.caller(), request.requestId(),
                    account.id(), now, available, batches, windows, scopes);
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
            var assetAvailable = a.quantityAt(AssetState.AVAILABLE, now);
            var assetPending = a.quantityAt(AssetState.PENDING, now);
            available = available.add(assetAvailable);
            pending = pending.add(assetPending);
            views.add(new AssetSnapshot(a.batch(), a.window(), state, a.registeredAt(), a.scope(), a.consumed(),
                    assetPending, assetAvailable, a.quantityAt(AssetState.EXPIRED, now), a.registeredExpired()));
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
                    .filter(a -> a.registeredAt() == null && a.stateAt(now) == AssetState.EXPIRED && a.remaining().units() > 0)
                    .map(a -> new ExpiredBatch(a.batch().id(), a.remaining(),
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
        UsageScope.validatePurpose(purpose);
        return store.read(tx -> {
            var account = requiredAccount(tx, accountId);
            Instant now = now();
            var assets = tx.lifecycleAssets(accountId);
            var snapshot = summarize(account, assets, now);
            return new EligibleBalance(accountId, purpose, now, snapshot.available(),
                    eligibleTotal(account, assets, purpose, now));
        });
    }

    private Quantity eligibleTotal(PointsAccount account, List<AssetView> assets, String purpose, Instant now) {
        var total = new Quantity(0, account.scale());
        for (var a : assets) {
            if (a.eligibleAt(purpose, now)) {
                total = total.add(a.remaining());
            }
        }
        return total;
    }

    public ConsumptionReceipt consume(ConsumptionRequest request) {
        Objects.requireNonNull(request);
        return store.write(tx -> {
            var prior = tx.consumption(request.caller(), request.requestId());
            if (prior.isPresent()) {
                var receipt = prior.get();
                if (!receipt.request().equals(request)) {
                    throw new DomainException("IDEMPOTENCY_CONFLICT");
                }
                return receipt;
            }
            var account = requiredAccount(tx, request.accountId());
            if (request.quantity().scale() != account.scale()) {
                throw new DomainException("UNIT_MISMATCH");
            }
            Instant now = now();
            var assets = tx.lifecycleAssets(account.id());
            var snapshot = summarize(account, assets, now);
            var eligible = eligibleTotal(account, assets, request.purpose(), now);
            if (snapshot.available().units() < request.quantity().units()) {
                throw new DomainException("INSUFFICIENT_BALANCE");
            }
            if (eligible.units() < request.quantity().units()) {
                throw new DomainException("INSUFFICIENT_ELIGIBLE_BALANCE");
            }
            var ordered = assets.stream().filter(a -> a.eligibleAt(request.purpose(), now))
                    .sorted(policy.order()).toList();
            var allocations = new ArrayList<ConsumptionAllocation>();
            long needed = request.quantity().units();
            for (var asset : ordered) {
                if (needed == 0) {
                    break;
                }
                long allocated = Math.min(needed, asset.remaining().units());
                allocations.add(new ConsumptionAllocation(asset.batch().id(), new Quantity(allocated, account.scale())));
                needed -= allocated;
            }
            if (needed != 0) {
                throw new IllegalStateException("Eligible balance and plan disagree");
            }
            var receipt = new ConsumptionReceipt(UUID.randomUUID().toString(), request, now, policy.version(),
                    snapshot.available().subtract(request.quantity()), eligible.subtract(request.quantity()), allocations);
            tx.appendConsumption(receipt, policy);
            return receipt;
        });
    }

    public Optional<ConsumptionReceipt> findConsumption(String caller, String requestId) {
        return store.read(tx -> tx.consumption(caller, requestId));
    }

    public Reservation.FreezeReceipt freeze(Reservation.Freeze request) {
        throw new UnsupportedOperationException("EXP-05 RED");
    }

    public Reservation.ActionReceipt act(Reservation.Action request) {
        throw new UnsupportedOperationException("EXP-05 RED");
    }

    public Optional<Reservation.Facts> findReservation(String id) {
        throw new UnsupportedOperationException("EXP-05 RED");
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private PointsAccount requiredAccount(GrantStore.Read tx, String id) {
        return tx.account(id).orElseThrow(() -> new DomainException("ACCOUNT_NOT_FOUND"));
    }
}
