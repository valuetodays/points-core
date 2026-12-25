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
            account.status().requireNewWork();
            Instant now = now();
            var snapshot = summarize(account, tx.lifecycleAssets(account.id()), now);
            var available = snapshot.available();
            var outstanding = available.add(snapshot.pending()).add(snapshot.frozen());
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

    static AccountSnapshot summarize(PointsAccount account, List<AssetView> assets, Instant now) {
        var available = new Quantity(0, account.scale());
        var pending = new Quantity(0, account.scale());
        var frozen = new Quantity(0, account.scale());
        var views = new ArrayList<AssetSnapshot>();
        for (var a : assets) {
            AssetState state = a.stateAt(now);
            var assetAvailable = a.quantityAt(AssetState.AVAILABLE, now);
            var assetPending = a.quantityAt(AssetState.PENDING, now);
            available = available.add(assetAvailable);
            pending = pending.add(assetPending);
            frozen = frozen.add(a.frozen());
            views.add(new AssetSnapshot(a.batch(), a.window(), state, a.registeredAt(), a.scope(), a.consumed(),
                    assetPending, assetAvailable, a.quantityAt(AssetState.EXPIRED, now), a.registeredExpired(), a.frozen(), a.revoked()));
        }
        // Validate the aggregate outstanding limit, not the historical issued or expired total.
        available.add(pending).add(frozen);
        return new AccountSnapshot(account.id(), now, available, pending, views, frozen);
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
            account.status().requireContinuation();
            Instant now = now();
            var expired = tx.lifecycleAssets(account.id()).stream()
                    .filter(a -> a.stateAt(now) == AssetState.EXPIRED && a.unreserved().units() > a.registeredExpired().units())
                    .map(a -> new ExpiredBatch(a.batch().id(), a.unreserved().subtract(a.registeredExpired()),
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
                total = total.add(a.unreserved());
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
            account.status().requireNewWork();
            if (request.quantity().scale() != account.scale()) {
                throw new DomainException("UNIT_MISMATCH");
            }
            Instant now = now();
            var assets = tx.lifecycleAssets(account.id());
            var snapshot = summarize(account, assets, now);
            var eligible = eligibleTotal(account, assets, request.purpose(), now);
            var allocations = select(account, assets, snapshot, eligible, request.quantity(), request.purpose(), now);
            var receipt = new ConsumptionReceipt(UUID.randomUUID().toString(), request, now, policy.version(),
                    snapshot.available().subtract(request.quantity()), eligible.subtract(request.quantity()), allocations);
            tx.appendConsumption(receipt, policy);
            return receipt;
        });
    }

    public Optional<ConsumptionReceipt> findConsumption(String caller, String requestId) {
        return store.read(tx -> tx.consumption(caller, requestId));
    }

    private List<ConsumptionAllocation> select(PointsAccount account, List<AssetView> assets,
                                                AccountSnapshot snapshot, Quantity eligible, Quantity quantity,
                                                String purpose, Instant now) {
        if (snapshot.available().units() < quantity.units()) {
            throw new DomainException("INSUFFICIENT_BALANCE");
        }
        if (eligible.units() < quantity.units()) {
            throw new DomainException("INSUFFICIENT_ELIGIBLE_BALANCE");
        }
        var ordered = assets.stream().filter(a -> a.eligibleAt(purpose, now))
                .sorted(policy.order()).toList();
        var allocations = new ArrayList<ConsumptionAllocation>();
        long needed = quantity.units();
        for (var asset : ordered) {
            if (needed == 0) {
                break;
            }
            long allocated = Math.min(needed, asset.unreserved().units());
            allocations.add(new ConsumptionAllocation(asset.batch().id(), new Quantity(allocated, account.scale())));
            needed -= allocated;
        }
        if (needed != 0) {
            throw new IllegalStateException("Eligible balance and plan disagree");
        }
        return List.copyOf(allocations);
    }

    public Reservation.FreezeReceipt freeze(Reservation.Freeze request) {
        Objects.requireNonNull(request);
        return store.write(tx -> {
            var prior = tx.freeze(request.caller(), request.requestId());
            if (prior.isPresent()) {
                if (!prior.get().request().equals(request)) {
                    throw new DomainException("IDEMPOTENCY_CONFLICT");
                }
                return prior.get();
            }
            var account = requiredAccount(tx, request.accountId());
            account.status().requireNewWork();
            if (account.scale() != request.quantity().scale()) {
                throw new DomainException("UNIT_MISMATCH");
            }
            Instant now = now();
            if (request.deadline() != null && !request.deadline().isAfter(now)) {
                throw new DomainException("INVALID_RESERVATION_DEADLINE");
            }
            var assets = tx.lifecycleAssets(account.id());
            var snapshot = summarize(account, assets, now);
            var eligible = eligibleTotal(account, assets, request.purpose(), now);
            var allocations = select(account, assets, snapshot, eligible, request.quantity(), request.purpose(), now);
            var receipt = new Reservation.FreezeReceipt(UUID.randomUUID().toString(), request, now, policy.version(),
                    snapshot.available().subtract(request.quantity()), eligible.subtract(request.quantity()),
                    snapshot.frozen().add(request.quantity()), allocations);
            tx.appendFreeze(receipt, policy);
            return receipt;
        });
    }

    public Reservation.ActionReceipt act(Reservation.Action request) {
        Objects.requireNonNull(request);
        return store.write(tx -> {
            var prior = tx.action(request.operation(), request.caller(), request.requestId());
            if (prior.isPresent()) {
                if (!prior.get().request().equals(request)) {
                    throw new DomainException("IDEMPOTENCY_CONFLICT");
                }
                return prior.get();
            }
            var account = requiredAccount(tx, request.accountId());
            account.status().requireContinuation();
            var facts = tx.reservation(request.reservationId())
                    .orElseThrow(() -> new DomainException("RESERVATION_NOT_FOUND"));
            var freeze = facts.freeze();
            if (!freeze.request().caller().equals(request.caller()) || !freeze.request().accountId().equals(request.accountId())) {
                throw new DomainException("RESERVATION_OWNER_MISMATCH");
            }
            if (account.scale() != request.quantity().scale()) {
                throw new DomainException("UNIT_MISMATCH");
            }
            if (facts.closed()) {
                throw new DomainException("RESERVATION_CLOSED");
            }
            if (request.quantity().units() > facts.remaining().units()) {
                throw new DomainException("RESERVATION_AMOUNT_EXCEEDED");
            }
            Instant now = now();
            var assets = tx.lifecycleAssets(account.id());
            var snapshot = summarize(account, assets, now);
            var eligible = eligibleTotal(account, assets, freeze.request().purpose(), now);
            var expired = new java.util.HashSet<String>();
            for (var a : assets) {
                if (a.stateAt(now) == AssetState.EXPIRED) {
                    expired.add(a.batch().id());
                }
            }
            var plan = ReservationPlanner.plan(facts, request, expired);
            var receipt = new Reservation.ActionReceipt(UUID.randomUUID().toString(), request, now, freeze.policyVersion(),
                    snapshot.available().add(plan.restored()), eligible.add(plan.restored()),
                    snapshot.frozen().subtract(plan.settled()).subtract(plan.released()),
                    facts.settled().add(plan.settled()), facts.released().add(plan.released()),
                    facts.remaining().subtract(plan.settled()).subtract(plan.released()), plan.effects());
            tx.appendAction(receipt);
            return receipt;
        });
    }

    public Optional<Reservation.Facts> findReservation(String id) {
        return store.read(tx -> tx.reservation(id));
    }

    public Optional<Reservation.View> reservationView(String id) {
        return store.read(tx -> tx.reservation(id).map(facts -> new Reservation.View(facts, now())));
    }

    public Optional<Reservation.FreezeReceipt> findFreeze(String caller, String key) {
        return store.read(tx -> tx.freeze(caller, key));
    }

    public Optional<Reservation.ActionReceipt> findReservationAction(String operation, String caller, String key) {
        return store.read(tx -> tx.action(operation, caller, key));
    }

    public Correction.RefundReceipt refund(Correction.Refund request) {
        Objects.requireNonNull(request);
        return store.write(tx -> {
            var prior = tx.refund(request.caller(), request.requestId());
            if (prior.isPresent()) {
                if (!prior.get().request().equals(request)) {
                    throw new DomainException("IDEMPOTENCY_CONFLICT");
                }
                return prior.get();
            }
            var account = requiredAccount(tx, request.accountId());
            account.status().requireContinuation();
            var original = requiredRefundable(tx, request.caller(), request.accountId(),
                    request.originalKind(), request.originalId());
            if (original.scale() != request.quantity().scale()) {
                throw new DomainException("UNIT_MISMATCH");
            }
            if (original.remaining().units() < request.quantity().units()) {
                throw new DomainException("REFUND_AMOUNT_EXCEEDED");
            }
            Instant now = now();
            var assets = tx.lifecycleAssets(account.id());
            var snapshot = summarize(account, assets, now);
            var plan = CorrectionPlanner.refund(original, request.quantity(), assets, now);
            // Expired refund effects consume no live account capacity.
            var after = snapshot.available().add(plan.restored());
            after.add(snapshot.pending()).add(snapshot.frozen());
            var receipt = new Correction.RefundReceipt(UUID.randomUUID().toString(), request, now,
                    original.policyVersion(), after, snapshot.pending(), snapshot.frozen(),
                    original.remaining().subtract(request.quantity()), plan.effects());
            tx.appendRefund(receipt);
            return receipt;
        });
    }

    public Correction.RevokeReceipt revoke(Correction.Revoke request) {
        Objects.requireNonNull(request);
        return store.write(tx -> {
            var prior = tx.revocation(request.caller(), request.requestId());
            if (prior.isPresent()) {
                if (!prior.get().request().equals(request)) {
                    throw new DomainException("IDEMPOTENCY_CONFLICT");
                }
                return prior.get();
            }
            var account = requiredAccount(tx, request.accountId());
            account.status().requireContinuation();
            var grant = requiredGrant(tx, request.caller(), request.accountId(), request.grantId());
            Instant now = now();
            var assets = tx.lifecycleAssets(account.id());
            var snapshot = summarize(account, assets, now);
            var current = CorrectionPlanner.revocable(grant.id(), assets, now);
            var plan = CorrectionPlanner.revoke(request, current, account.scale());
            var receipt = new Correction.RevokeReceipt(UUID.randomUUID().toString(), request, now,
                    snapshot.available().subtract(plan.available()), snapshot.pending().subtract(plan.pending()),
                    snapshot.frozen(), plan.effects());
            tx.appendRevocation(receipt);
            return receipt;
        });
    }

    public Correction.Refundable refundable(String caller, String accountId, Correction.OriginalKind kind, String originalId) {
        return store.read(tx -> requiredRefundable(tx, caller, accountId, kind, originalId));
    }

    private Correction.Refundable requiredRefundable(GrantStore.Read tx, String caller, String accountId,
                                                      Correction.OriginalKind kind, String id) {
        var original = tx.refundable(kind, id).orElseThrow(() -> new DomainException("REFUND_ORIGINAL_NOT_FOUND"));
        requireCorrectionOwner(caller, accountId, original.caller(), original.accountId());
        return original;
    }

    public Correction.RevocableView revocable(String caller, String accountId, String grantId) {
        return store.read(tx -> {
            var grant = requiredGrant(tx, caller, accountId, grantId);
            return CorrectionPlanner.revocable(grant.id(), tx.lifecycleAssets(accountId), now());
        });
    }

    private GrantReceipt requiredGrant(GrantStore.Read tx, String caller, String accountId, String id) {
        var grant = tx.grantById(id).orElseThrow(() -> new DomainException("REVOCATION_GRANT_NOT_FOUND"));
        requireCorrectionOwner(caller, accountId, grant.caller(), grant.accountId());
        return grant;
    }

    private void requireCorrectionOwner(String caller, String accountId, String originalCaller, String originalAccount) {
        if (!originalCaller.equals(caller) || !originalAccount.equals(accountId)) {
            throw new DomainException("CORRECTION_OWNER_MISMATCH");
        }
    }

    public Optional<Correction.RefundReceipt> findRefund(String caller, String requestId) {
        return store.read(tx -> tx.refund(caller, requestId));
    }

    public Optional<Correction.RevokeReceipt> findRevocation(String caller, String requestId) {
        return store.read(tx -> tx.revocation(caller, requestId));
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private PointsAccount requiredAccount(GrantStore.Read tx, String id) {
        return tx.account(id).orElseThrow(() -> new DomainException("ACCOUNT_NOT_FOUND"));
    }
}
