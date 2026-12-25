package io.github.valuetodays.points.infrastructure;

import io.github.valuetodays.points.application.GrantReceipt;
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
                    return Optional.of(new GrantReceipt(id, caller, requestId, r.getString("account_id"),
                            Instant.parse(r.getString("occurred_at")), new Quantity(r.getLong("balance_after"), r.getInt("scale")),
                            batchList("SELECT * FROM grant_batch WHERE grant_id=? ORDER BY ordinal", id)));
                }
            } catch (SQLException ex) {
                throw new StorageException("Find grant", ex);
            }
        }

        @Override public List<AssetBatch> assets(String accountId) {
            return batchList("SELECT * FROM grant_batch WHERE account_id=? ORDER BY grant_id, ordinal", accountId);
        }

        @Override public Quantity balance(PointsAccount account) {
            try (var p = c.prepareStatement("SELECT COALESCE(SUM(units),0) FROM grant_batch WHERE account_id=?")) {
                p.setString(1, account.id());
                try (var r = p.executeQuery()) {
                    if (!r.next()) {
                        throw new IllegalStateException("Missing aggregate result");
                    }
                    return new Quantity(r.getLong(1), account.scale());
                }
            } catch (SQLException ex) {
                throw new StorageException("Query grant balance", ex);
            }
        }

        private List<AssetBatch> batchList(String sql, String key) {
            try (var p = c.prepareStatement(sql)) {
                p.setString(1, key);
                try (var r = p.executeQuery()) {
                    var batches = new ArrayList<AssetBatch>();
                    while (r.next()) {
                        batches.add(new AssetBatch(r.getString("id"), r.getString("account_id"), r.getString("nature"),
                                new SourceRef(r.getString("source_domain"), r.getString("source_type"), r.getString("source_reference")),
                                new Quantity(r.getLong("units"), r.getInt("scale"))));
                    }
                    return List.copyOf(batches);
                }
            } catch (SQLException ex) {
                throw new StorageException("Query grant batches", ex);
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
                        s.setInt(3, ordinal++);
                        s.setString(4, b.accountId());
                        s.setInt(5, b.originalQuantity().scale());
                        s.setString(6, b.nature());
                        s.setString(7, b.source().domain());
                        s.setString(8, b.source().type());
                        s.setString(9, b.source().reference());
                        s.setLong(10, b.originalQuantity().units());
                        s.executeUpdate();
                    }
                }
            } catch (SQLException ex) {
                throw new StorageException("Append grant and batches", ex);
            }
        }
    }
}
