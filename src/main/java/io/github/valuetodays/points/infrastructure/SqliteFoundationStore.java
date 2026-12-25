package io.github.valuetodays.points.infrastructure;

import io.github.valuetodays.points.application.port.FoundationStore;
import io.github.valuetodays.points.application.port.StorageException;
import io.github.valuetodays.points.domain.*;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Optional;

/** File-backed reference store for immutable EXP-01 metadata, not a transaction engine. */
public final class SqliteFoundationStore implements FoundationStore {
    private final String url;

    public SqliteFoundationStore(Path file) {
        url = "jdbc:sqlite:" + file.toAbsolutePath();
        try (var c = open(); var sql = c.createStatement()) {
            c.setAutoCommit(false);
            sql.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS account (
                        id TEXT PRIMARY KEY NOT NULL,
                        owner_type TEXT NOT NULL,
                        owner_id TEXT NOT NULL,
                        scale INTEGER NOT NULL CHECK(scale BETWEEN 0 AND 18),
                        status TEXT NOT NULL CHECK(status = 'ACTIVE'),
                        UNIQUE(id, scale)
                    ) STRICT
                    """);
            sql.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS asset_batch (
                        id TEXT PRIMARY KEY NOT NULL,
                        account_id TEXT NOT NULL,
                        nature TEXT NOT NULL,
                        source_domain TEXT NOT NULL,
                        source_type TEXT NOT NULL,
                        source_reference TEXT NOT NULL,
                        units INTEGER NOT NULL CHECK(units > 0),
                        scale INTEGER NOT NULL CHECK(scale BETWEEN 0 AND 18),
                        FOREIGN KEY(account_id, scale) REFERENCES account(id, scale)
                    ) STRICT
                    """);
            SqliteAccountState.initialize(sql);
            c.commit();
        } catch (SQLException ex) {
            throw new StorageException("Initialize SQLite foundation", ex);
        }
    }

    private Connection open() throws SQLException {
        Connection c = DriverManager.getConnection(url);
        try (var s = c.createStatement()) {
            s.execute("PRAGMA foreign_keys=ON");
            s.execute("PRAGMA busy_timeout=5000");
            return c;
        } catch (SQLException ex) {
            c.close();
            throw ex;
        }
    }

    @Override public void insertAccount(PointsAccount account) {
        try (var c = open(); var s = c.prepareStatement("INSERT INTO account VALUES (?, ?, ?, ?, ?)")) {
            s.setString(1, account.id());
            s.setString(2, account.owner().type());
            s.setString(3, account.owner().id());
            s.setInt(4, account.scale());
            s.setString(5, account.status().name());
            s.executeUpdate();
        } catch (SQLException ex) {
            throw new StorageException("Insert account", ex);
        }
    }

    @Override public void insertOriginalBatch(AssetBatch batch) {
        try (var c = open(); var s = c.prepareStatement("INSERT INTO asset_batch VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            s.setString(1, batch.id());
            s.setString(2, batch.accountId());
            s.setString(3, batch.nature());
            s.setString(4, batch.source().domain());
            s.setString(5, batch.source().type());
            s.setString(6, batch.source().reference());
            s.setLong(7, batch.originalQuantity().units());
            s.setInt(8, batch.originalQuantity().scale());
            s.executeUpdate();
        } catch (SQLException ex) {
            throw new StorageException("Insert original batch", ex);
        }
    }

    @Override public Optional<PointsAccount> findAccount(String id) {
        try (var c = open(); var s = c.prepareStatement("SELECT * FROM account WHERE id=?")) {
            s.setString(1, id);
            try (var rows = s.executeQuery()) {
                if (!rows.next()) {
                    return Optional.empty();
                }
                return Optional.of(new PointsAccount(rows.getString("id"),
                        new OwnerRef(rows.getString("owner_type"), rows.getString("owner_id")), rows.getInt("scale"),
                        SqliteAccountState.load(c,id).status()));
            }
        } catch (SQLException ex) {
            throw new StorageException("Find account", ex);
        }
    }

    @Override public Optional<AssetBatch> findBatch(String id) {
        try (var c = open(); var s = c.prepareStatement("SELECT * FROM asset_batch WHERE id=?")) {
            s.setString(1, id);
            try (var rows = s.executeQuery()) {
                if (!rows.next()) {
                    return Optional.empty();
                }
                return Optional.of(new AssetBatch(rows.getString("id"), rows.getString("account_id"), rows.getString("nature"),
                        new SourceRef(rows.getString("source_domain"), rows.getString("source_type"), rows.getString("source_reference")),
                        new Quantity(rows.getLong("units"), rows.getInt("scale"))));
            }
        } catch (SQLException ex) {
            throw new StorageException("Find original batch", ex);
        }
    }
}
