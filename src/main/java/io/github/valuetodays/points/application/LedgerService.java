package io.github.valuetodays.points.application;

import io.github.valuetodays.points.application.port.GrantStore;
import java.time.*;
import java.util.Optional;

/** Read-only application operations. */
public final class LedgerService {
    private final GrantStore store;
    private final Clock clock;
    public LedgerService(GrantStore store,Clock clock) {
        this.store=java.util.Objects.requireNonNull(store);
        this.clock=java.util.Objects.requireNonNull(clock);
    }
    public Ledger.Page page(Ledger.Filter filter) {
        throw new UnsupportedOperationException("EXP-07 RED");
    }
    public Optional<Ledger.Transaction> detail(String accountId,Ledger.Ref ref) {
        throw new UnsupportedOperationException("EXP-07 RED");
    }
    public AccountSnapshot historical(String accountId,Instant at) {
        throw new UnsupportedOperationException("EXP-07 RED");
    }
    public Ledger.Audit audit(String accountId) {
        throw new UnsupportedOperationException("EXP-07 RED");
    }
}
