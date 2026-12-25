package io.github.valuetodays.points.application;

import io.github.valuetodays.points.application.port.GrantStore;
import java.time.Clock;
import java.util.Optional;

/** Explicit account provisioning, without issuing points. */
public final class AccountService {
    public AccountService(GrantStore store, Clock clock) {}
    public AccountLifecycle.OpenReceipt open(AccountLifecycle.Open request) {
        throw new UnsupportedOperationException("EXP-09A");
    }
    public AccountLifecycle.View account(String accountId) {
        throw new UnsupportedOperationException("EXP-09A");
    }
    public Optional<AccountLifecycle.OpenReceipt> findOpen(String caller, String requestId) {
        throw new UnsupportedOperationException("EXP-09A");
    }
}
