package io.github.valuetodays.points.infrastructure;

import io.github.valuetodays.points.application.*;
import io.github.valuetodays.points.application.port.GrantStore;
import io.github.valuetodays.points.application.port.StorageException;
import io.github.valuetodays.points.domain.*;
import java.nio.file.Path;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;

/** Append-only grant ledger; foundation raw rows are not part of this ledger. */
public final class SqliteGrantStore implements GrantStore {
    private final String url;

    public SqliteGrantStore(Path file) {
        new SqliteFoundationStore(file);
        url = "jdbc:sqlite:" + file.toAbsolutePath();
        transaction(true, c -> {
            try (var s = c.createStatement()) {
                s.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS grant_tx (
                            id TEXT PRIMARY KEY NOT NULL,
                            caller TEXT NOT NULL, request_id TEXT NOT NULL,
                            account_id TEXT NOT NULL, scale INTEGER NOT NULL,
                            occurred_at TEXT NOT NULL, balance_after INTEGER NOT NULL CHECK(balance_after >= 0),
                            UNIQUE(caller, request_id), UNIQUE(id, account_id, scale),
                            FOREIGN KEY(account_id, scale) REFERENCES account(id, scale)
                        ) STRICT
                        """);
                s.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS grant_batch (
                            id TEXT PRIMARY KEY NOT NULL, grant_id TEXT NOT NULL,
                            ordinal INTEGER NOT NULL CHECK(ordinal >= 0),
                            account_id TEXT NOT NULL, scale INTEGER NOT NULL,
                            nature TEXT NOT NULL, source_domain TEXT NOT NULL, source_type TEXT NOT NULL,
                            source_reference TEXT NOT NULL, units INTEGER NOT NULL CHECK(units > 0),
                            UNIQUE(grant_id, ordinal),
                            FOREIGN KEY(grant_id,account_id,scale) REFERENCES grant_tx(id,account_id,scale)
                        ) STRICT
                        """);
                s.executeUpdate("CREATE INDEX IF NOT EXISTS grant_batch_account ON grant_batch(account_id)");
                s.executeUpdate("CREATE UNIQUE INDEX IF NOT EXISTS grant_batch_identity_account ON grant_batch(id,account_id)");
                s.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS grant_validity (
                            batch_id TEXT PRIMARY KEY NOT NULL, requested_start TEXT,
                            effective_at TEXT NOT NULL, expires_at TEXT,
                            FOREIGN KEY(batch_id) REFERENCES grant_batch(id)
                        ) STRICT
                        """);
                s.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS expiration_scan (
                            id TEXT PRIMARY KEY NOT NULL, caller TEXT NOT NULL, request_id TEXT NOT NULL,
                            account_id TEXT NOT NULL, registered_at TEXT NOT NULL,
                            UNIQUE(caller, request_id), UNIQUE(id,account_id),
                            FOREIGN KEY(account_id) REFERENCES account(id)
                        ) STRICT
                        """);
                s.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS expiration_entry (
                            batch_id TEXT PRIMARY KEY NOT NULL, scan_id TEXT NOT NULL, account_id TEXT NOT NULL,
                            ordinal INTEGER NOT NULL CHECK(ordinal >= 0), units INTEGER NOT NULL CHECK(units > 0),
                            scale INTEGER NOT NULL CHECK(scale BETWEEN 0 AND 18), expires_at TEXT NOT NULL,
                            UNIQUE(scan_id,ordinal),
                            FOREIGN KEY(scan_id,account_id) REFERENCES expiration_scan(id,account_id),
                            FOREIGN KEY(batch_id,account_id) REFERENCES grant_batch(id,account_id),
                            FOREIGN KEY(batch_id) REFERENCES grant_validity(batch_id)
                        ) STRICT
                        """);
                return null;
            } catch (SQLException ex) {
                throw new StorageException("Initialize grant ledger", ex);
            }
        });
    }

    private <T> T transaction(boolean write, Function<Connection, T> fn) {
        try (var c = DriverManager.getConnection(url); var s = c.createStatement()) {
            s.execute("PRAGMA foreign_keys=ON");
            s.execute("PRAGMA busy_timeout=10000");
            s.execute(write ? "BEGIN IMMEDIATE" : "BEGIN");
            try {
                T result = fn.apply(c);
                s.execute("COMMIT");
                return result;
            } catch (SQLException | RuntimeException | Error ex) {
                try {
                    s.execute("ROLLBACK");
                } catch (SQLException rollback) {
                    ex.addSuppressed(rollback);
                }
                throw ex;
            }
        } catch (SQLException ex) {
            throw new StorageException("Grant transaction", ex);
        }
    }

    @Override public <T> T write(Function<Write, T> fn) {
        return transaction(true, c -> fn.apply(new Session(c)));
    }

    @Override public <T> T read(Function<Read, T> fn) {
        return transaction(false, c -> fn.apply(new Session(c)));
    }

    private static final class Session implements Write {
        private final Connection c;

        Session(Connection c) {
            this.c = c;
        }

        @Override public Optional<PointsAccount> account(String id) {
            try (var p = c.prepareStatement("SELECT id,owner_type,owner_id,scale FROM account WHERE id=?")) {
                p.setString(1, id);
                try (var r = p.executeQuery()) {
                    if (!r.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(new PointsAccount(r.getString("id"),
                            new OwnerRef(r.getString("owner_type"), r.getString("owner_id")), r.getInt("scale")));
                }
            } catch (SQLException ex) {
                throw new StorageException("Find grant account", ex);
            }
        }

        @Override public Optional<GrantReceipt> grant(String caller, String requestId) {
            try (var p = c.prepareStatement("SELECT * FROM grant_tx WHERE caller=? AND request_id=?")) {
                p.setString(1, caller);
                p.setString(2, requestId);
                try (var r = p.executeQuery()) {
                    if (!r.next()) {
                        return Optional.empty();
                    }
                    String id = r.getString("id");
                    var assets = batchList("WHERE b.grant_id=? ORDER BY b.ordinal", id);
                    return Optional.of(new GrantReceipt(id, caller, requestId, r.getString("account_id"),
                            Instant.parse(r.getString("occurred_at")), new Quantity(r.getLong("balance_after"), r.getInt("scale")),
                            assets.stream().map(AssetView::batch).toList(),
                            assets.stream().map(AssetView::window).toList()));
                }
            } catch (SQLException ex) {
                throw new StorageException("Find grant", ex);
            }
        }

        @Override public List<AssetView> lifecycleAssets(String accountId) {
            return batchList("WHERE b.account_id=? ORDER BY b.grant_id,b.ordinal", accountId);
        }

        private static Instant time(String value) {
            return value == null ? null : Instant.parse(value);
        }

        private List<AssetView> batchList(String filter, String key) {
            String sql = """
                    SELECT b.*, t.occurred_at, v.requested_start, v.effective_at, v.expires_at, e.registered_at
                    FROM grant_batch b
                    JOIN grant_tx t ON t.id=b.grant_id
                    LEFT JOIN grant_validity v ON v.batch_id=b.id
                    LEFT JOIN expiration_entry x ON x.batch_id=b.id
                    LEFT JOIN expiration_scan e ON e.id=x.scan_id
                    """ + filter;
            try (var p = c.prepareStatement(sql)) {
                p.setString(1, key);
                try (var r = p.executeQuery()) {
                    var assets = new ArrayList<AssetView>();
                    while (r.next()) {
                        var batch = new AssetBatch(r.getString("id"), r.getString("account_id"), r.getString("nature"),
                                new SourceRef(r.getString("source_domain"), r.getString("source_type"), r.getString("source_reference")),
                                new Quantity(r.getLong("units"), r.getInt("scale")));
                        var intent = new ValidityIntent(time(r.getString("requested_start")), time(r.getString("expires_at")));
                        Instant effective = time(r.getString("effective_at"));
                        // Original EXP-02 rows are immediate and permanent; keep exact historical timestamps.
                        if (effective == null) {
                            effective = Instant.parse(r.getString("occurred_at"));
                        }
                        assets.add(new AssetView(batch, new ValidityWindow(intent, effective), time(r.getString("registered_at"))));
                    }
                    return List.copyOf(assets);
                }
            } catch (SQLException ex) {
                throw new StorageException("Query grant batches", ex);
            }
        }

        @Override public Optional<ExpirationReceipt> expiration(String caller, String requestId) {
            try (var p = c.prepareStatement("SELECT * FROM expiration_scan WHERE caller=? AND request_id=?")) {
                p.setString(1, caller);
                p.setString(2, requestId);
                try (var r = p.executeQuery()) {
                    if (!r.next()) {
                        return Optional.empty();
                    }
                    String id = r.getString("id");
                    var entries = new ArrayList<ExpiredBatch>();
                    try (var x = c.prepareStatement("SELECT * FROM expiration_entry WHERE scan_id=? ORDER BY ordinal")) {
                        x.setString(1, id);
                        try (var rows = x.executeQuery()) {
                            while (rows.next()) {
                                entries.add(new ExpiredBatch(rows.getString("batch_id"),
                                        new Quantity(rows.getLong("units"), rows.getInt("scale")),
                                        Instant.parse(rows.getString("expires_at"))));
                            }
                        }
                    }
                    return Optional.of(new ExpirationReceipt(id,
                            new ExpirationRequest(caller, requestId, r.getString("account_id")),
                            Instant.parse(r.getString("registered_at")), entries));
                }
            } catch (SQLException ex) {
                throw new StorageException("Find expiration", ex);
            }
        }

        @Override public void appendExpiration(ExpirationReceipt receipt) {
            try (var p = c.prepareStatement("INSERT INTO expiration_scan VALUES (?,?,?,?,?)")) {
                p.setString(1, receipt.id());
                p.setString(2, receipt.request().caller());
                p.setString(3, receipt.request().requestId());
                p.setString(4, receipt.request().accountId());
                p.setString(5, receipt.registeredAt().toString());
                p.executeUpdate();
                int ordinal = 0;
                for (var b : receipt.batches()) {
                    try (var s = c.prepareStatement("INSERT INTO expiration_entry VALUES (?,?,?,?,?,?,?)")) {
                        s.setString(1, b.batchId());
                        s.setString(2, receipt.id());
                        s.setString(3, receipt.request().accountId());
                        s.setInt(4, ordinal++);
                        s.setLong(5, b.quantity().units());
                        s.setInt(6, b.quantity().scale());
                        s.setString(7, b.expiresAt().toString());
                        s.executeUpdate();
                    }
                }
            } catch (SQLException ex) {
                throw new StorageException("Append expiration", ex);
            }
        }

        @Override public void append(GrantReceipt receipt) {
            try (var p = c.prepareStatement("INSERT INTO grant_tx VALUES (?,?,?,?,?,?,?)")) {
                p.setString(1, receipt.id());
                p.setString(2, receipt.caller());
                p.setString(3, receipt.requestId());
                p.setString(4, receipt.accountId());
                p.setInt(5, receipt.balanceAfter().scale());
                p.setString(6, receipt.occurredAt().toString());
                p.setLong(7, receipt.balanceAfter().units());
                p.executeUpdate();
                int ordinal = 0;
                for (var b : receipt.batches()) {
                    try (var s = c.prepareStatement("INSERT INTO grant_batch VALUES (?,?,?,?,?,?,?,?,?,?)")) {
                        s.setString(1, b.id());
                        s.setString(2, receipt.id());
                        s.setInt(3, ordinal);
                        s.setString(4, b.accountId());
                        s.setInt(5, b.originalQuantity().scale());
                        s.setString(6, b.nature());
                        s.setString(7, b.source().domain());
                        s.setString(8, b.source().type());
                        s.setString(9, b.source().reference());
                        s.setLong(10, b.originalQuantity().units());
                        s.executeUpdate();
                    }
                    var window = receipt.windows().get(ordinal++);
                    try (var v = c.prepareStatement("INSERT INTO grant_validity VALUES (?,?,?,?)")) {
                        v.setString(1, b.id());
                        v.setString(2, window.intent().requestedStart() == null ? null : window.intent().requestedStart().toString());
                        v.setString(3, window.effectiveAt().toString());
                        v.setString(4, window.intent().expiresAt() == null ? null : window.intent().expiresAt().toString());
                        v.executeUpdate();
                    }
                }
            } catch (SQLException ex) {
                throw new StorageException("Append grant and batches", ex);
            }
        }
    }
}
