package io.github.valuetodays.points.application;

import io.github.valuetodays.points.application.port.GrantStore;
import io.github.valuetodays.points.domain.*;
import java.util.List;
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
            if (tx.accountTransition(request.caller(),request.requestId()).isPresent()) {
                throw new DomainException("IDEMPOTENCY_CONFLICT");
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
            var history=tx.accountHistory(accountId);
            long revision=history.isEmpty()?0:history.getLast().revision();
            return new AccountLifecycle.View(account,revision,opening.map(AccountLifecycle.OpenReceipt::occurredAt).orElse(null));
        });
    }
    public Optional<AccountLifecycle.OpenReceipt> findOpen(String caller, String requestId) {
        return store.read(tx->tx.accountOpen(caller,requestId));
    }

    public AccountLifecycle.TransitionReceipt transition(AccountLifecycle.Transition request) {
        Objects.requireNonNull(request);
        return store.write(tx->{
            var prior=tx.accountTransition(request.caller(),request.requestId());
            if (prior.isPresent()) {
                if (!prior.get().request().equals(request)) {
                    throw new DomainException("IDEMPOTENCY_CONFLICT");
                }
                return prior.get();
            }
            if (tx.accountOpen(request.caller(),request.requestId()).isPresent()) {
                throw new DomainException("IDEMPOTENCY_CONFLICT");
            }
            var account=tx.account(request.accountId()).orElseThrow(()->new DomainException("ACCOUNT_NOT_FOUND"));
            var history=tx.accountHistory(request.accountId());
            long revision=history.isEmpty()?0:history.getLast().revision();
            if (request.expectedRevision()!=revision) {
                throw new DomainException("ACCOUNT_REVISION_MISMATCH");
            }
            var after=account.status().next(request.action());
            // CLOSE requires responsibility verification implemented in EXP-09D.
            if (request.action()==AccountAction.CLOSE) {
                throw new DomainException("ACCOUNT_CLOSE_NOT_IMPLEMENTED");
            }
            long next;
            try { next=Math.addExact(revision,1); }
            catch(ArithmeticException ex) { throw new DomainException("ACCOUNT_REVISION_OVERFLOW"); }
            var receipt=new AccountLifecycle.TransitionReceipt(UUID.randomUUID().toString(),request,
                    clock.instant().truncatedTo(ChronoUnit.MICROS),account.status(),after,next);
            tx.appendAccountTransition(receipt);
            return receipt;
        });
    }
    public Optional<AccountLifecycle.TransitionReceipt> findTransition(String caller,String requestId) {
        return store.read(tx->tx.accountTransition(caller,requestId));
    }
    public List<AccountLifecycle.TransitionReceipt> history(String accountId) {
        return store.read(tx->{
            tx.account(accountId).orElseThrow(()->new DomainException("ACCOUNT_NOT_FOUND"));
            return tx.accountHistory(accountId);
        });
    }
}
