package io.github.valuetodays.points.application;

import io.github.valuetodays.points.application.port.GrantStore;
import io.github.valuetodays.points.domain.DomainException;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Explicit account provisioning, without issuing points. */
public final class AccountService {
    private final GrantStore store;
    private final Clock clock;
    public AccountService(GrantStore store, Clock clock) {
        this.store=Objects.requireNonNull(store);
        this.clock=Objects.requireNonNull(clock);
    }
    public AccountLifecycle.OpenReceipt open(AccountLifecycle.Open request) {
        Objects.requireNonNull(request);
        return store.write(tx->{
            var prior=tx.accountOpen(request.caller(),request.requestId());
            if (prior.isPresent()) {
                if (!prior.get().request().equals(request)) {
                    throw new DomainException("IDEMPOTENCY_CONFLICT");
                }
                return prior.get();
            }
            if (tx.account(request.accountId()).isPresent()) {
                throw new DomainException("ACCOUNT_ALREADY_EXISTS");
            }
            var receipt=new AccountLifecycle.OpenReceipt(UUID.randomUUID().toString(),request,
                    clock.instant().truncatedTo(ChronoUnit.MICROS));
            tx.appendAccountOpen(receipt);
            return receipt;
        });
    }
    public AccountLifecycle.View account(String accountId) {
        return store.read(tx->{
            var account=tx.account(accountId).orElseThrow(()->new DomainException("ACCOUNT_NOT_FOUND"));
            var opening=tx.accountOpening(accountId);
            return new AccountLifecycle.View(account,0,opening.map(AccountLifecycle.OpenReceipt::occurredAt).orElse(null));
        });
    }
    public Optional<AccountLifecycle.OpenReceipt> findOpen(String caller, String requestId) {
        return store.read(tx->tx.accountOpen(caller,requestId));
    }

    public AccountLifecycle.TransitionReceipt transition(AccountLifecycle.Transition request) {
        throw new UnsupportedOperationException("EXP-09B/C");
    }
    public Optional<AccountLifecycle.TransitionReceipt> findTransition(String caller,String requestId) {
        throw new UnsupportedOperationException("EXP-09B/C");
    }
    public java.util.List<AccountLifecycle.TransitionReceipt> history(String accountId) {
        throw new UnsupportedOperationException("EXP-09B/C");
    }
}
