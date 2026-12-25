package io.github.valuetodays.points.recharge.infrastructure;

import io.github.valuetodays.points.domain.OwnerRef;
import io.github.valuetodays.points.domain.Quantity;
import io.github.valuetodays.points.recharge.application.RechargeRepository;
import io.github.valuetodays.points.recharge.domain.*;
import java.nio.file.Path;
import java.sql.*;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/** Independent recharge database. No access to the core ledger or marketing tables. */
public final class SqliteRechargeRepository implements RechargeRepository {
    private final String url;

    public SqliteRechargeRepository(Path database) {
        url = "jdbc:sqlite:" + Objects.requireNonNull(database).toAbsolutePath();
        transaction(true, c -> {
            try (var st = c.createStatement()) {
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS recharge_package (
                        id TEXT PRIMARY KEY NOT NULL,
                        currency TEXT NOT NULL,
                        money_units INTEGER NOT NULL CHECK(money_units > 0),
                        money_scale INTEGER NOT NULL CHECK(money_scale BETWEEN 0 AND 18),
                        point_units INTEGER NOT NULL CHECK(point_units > 0),
                        point_scale INTEGER NOT NULL CHECK(point_scale BETWEEN 0 AND 18),
                        enabled INTEGER NOT NULL CHECK(enabled IN (0,1))
                    ) STRICT
                    """);
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS recharge_package_operation (
                        caller TEXT NOT NULL, request_id TEXT NOT NULL,
                        kind TEXT NOT NULL CHECK(kind IN ('CREATE','REVISE','ENABLE')),
                        id TEXT NOT NULL REFERENCES recharge_package(id),
                        currency TEXT NOT NULL,
                        money_units INTEGER NOT NULL CHECK(money_units > 0),
                        money_scale INTEGER NOT NULL CHECK(money_scale BETWEEN 0 AND 18),
                        point_units INTEGER NOT NULL CHECK(point_units > 0),
                        point_scale INTEGER NOT NULL CHECK(point_scale BETWEEN 0 AND 18),
                        enabled INTEGER NOT NULL CHECK(enabled IN (0,1)),
                        occurred_at TEXT NOT NULL,
                        PRIMARY KEY(caller,request_id)
                    ) STRICT
                    """);
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS recharge_order (
                        id TEXT PRIMARY KEY NOT NULL,
                        caller TEXT NOT NULL, request_id TEXT NOT NULL,
                        package_id TEXT NOT NULL REFERENCES recharge_package(id),
                        currency TEXT NOT NULL,
                        money_units INTEGER NOT NULL CHECK(money_units > 0),
                        money_scale INTEGER NOT NULL CHECK(money_scale BETWEEN 0 AND 18),
                        point_units INTEGER NOT NULL CHECK(point_units > 0),
                        point_scale INTEGER NOT NULL CHECK(point_scale BETWEEN 0 AND 18),
                        owner_type TEXT NOT NULL, owner_id TEXT NOT NULL,
                        account_id TEXT NOT NULL,
                        created_at TEXT NOT NULL, expires_at TEXT NOT NULL, cancelled_at TEXT,
                        UNIQUE(caller,request_id)
                    ) STRICT
                    """);
                return null;
            } catch (SQLException e) {
                throw failure(e);
            }
        });
    }

    @Override
    public <T> T write(Function<Session,T> operation) {
        return transaction(true,c -> operation.apply(new SqlSession(c)));
    }

    @Override
    public <T> T read(Function<Session,T> operation) {
        return transaction(false,c -> operation.apply(new SqlSession(c)));
    }

    private Connection connect() throws SQLException {
        var connection = DriverManager.getConnection(url);
        try (var st = connection.createStatement()) {
            st.execute("PRAGMA busy_timeout=10000");
            st.execute("PRAGMA foreign_keys=ON");
        } catch (SQLException e) {
            connection.close();
            throw e;
        }
        return connection;
    }

    private <T> T transaction(boolean write,Function<Connection,T> action) {
        try (var connection = connect(); var st = connection.createStatement()) {
            if (!write) {
                st.execute("PRAGMA query_only=ON");
            }
            st.execute(write ? "BEGIN IMMEDIATE" : "BEGIN");
            try {
                var result = action.apply(connection);
                st.execute("COMMIT");
                return result;
            } catch (SQLException | RuntimeException | Error e) {
                try {
                    st.execute("ROLLBACK");
                } catch (SQLException rollbackFailure) {
                    e.addSuppressed(rollbackFailure);
                }
                throw e;
            }
        } catch (SQLException e) {
            throw failure(e);
        }
    }

    private static IllegalStateException failure(SQLException cause) {
        return new IllegalStateException("Recharge SQLite storage failure",cause);
    }

    private static final class SqlSession implements Session {
        private final Connection connection;
        private SqlSession(Connection connection) {
            this.connection = connection;
        }

        @FunctionalInterface
        private interface Mapper<T> { T read(ResultSet rows) throws SQLException; }

        private <T> Optional<T> query(String sql,Mapper<T> mapper,Object... args) {
            try (var st = connection.prepareStatement(sql)) {
                bind(st,args);
                try (var rows = st.executeQuery()) {
                    if (!rows.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(mapper.read(rows));
                }
            } catch (SQLException e) {
                throw failure(e);
            }
        }

        private void mutate(String sql,Object... args) {
            try (var st = connection.prepareStatement(sql)) {
                bind(st,args);
                if (st.executeUpdate()!=1) {
                    throw new IllegalStateException("Expected one recharge row changed");
                }
            } catch (SQLException e) {
                throw failure(e);
            }
        }

        private static void bind(PreparedStatement st,Object... args) throws SQLException {
            for (int i=0;i<args.length;i++) {
                st.setObject(i+1,args[i]);
            }
        }

        private static Money price(ResultSet row) throws SQLException {
            return new Money(row.getString("currency"),row.getLong("money_units"),row.getInt("money_scale"));
        }

        private static Quantity points(ResultSet row) throws SQLException {
            return new Quantity(row.getLong("point_units"),row.getInt("point_scale"));
        }

        private static RechargePackage offer(ResultSet row) throws SQLException {
            return new RechargePackage(row.getString("id"),price(row),points(row),row.getInt("enabled")==1);
        }

        private static RechargeOrder order(ResultSet row) throws SQLException {
            String cancelled = row.getString("cancelled_at");
            return new RechargeOrder(row.getString("id"),row.getString("package_id"),price(row),points(row),
                    new OwnerRef(row.getString("owner_type"),row.getString("owner_id")),row.getString("account_id"),
                    Instant.parse(row.getString("created_at")),Instant.parse(row.getString("expires_at")),
                    cancelled == null ? null : Instant.parse(cancelled));
        }

        @Override
        public Optional<RechargePackage> packageById(String id) {
            return query("SELECT * FROM recharge_package WHERE id=?",SqlSession::offer,id);
        }

        @Override
        public Optional<PackageReceipt> packageOperation(String caller,String request) {
            return query("SELECT * FROM recharge_package_operation WHERE caller=? AND request_id=?",
                    row -> new PackageReceipt(row.getString("kind"),offer(row)),caller,request);
        }

        @Override
        public void savePackage(RechargePackage p) {
            mutate("""
                INSERT INTO recharge_package(id,currency,money_units,money_scale,point_units,point_scale,enabled)
                VALUES(?,?,?,?,?,?,?)
                ON CONFLICT(id) DO UPDATE SET currency=excluded.currency,money_units=excluded.money_units,
                money_scale=excluded.money_scale,point_units=excluded.point_units,point_scale=excluded.point_scale,
                enabled=excluded.enabled
                """,p.id(),p.price().currency(),p.price().units(),p.price().scale(),
                    p.points().units(),p.points().scale(),p.enabled()?1:0);
        }

        @Override
        public void insertPackageOperation(String caller,String request,PackageReceipt receipt,Instant at) {
            var p = receipt.result();
            mutate("""
                INSERT INTO recharge_package_operation(caller,request_id,kind,id,currency,money_units,
                money_scale,point_units,point_scale,enabled,occurred_at) VALUES(?,?,?,?,?,?,?,?,?,?,?)
                """,caller,request,receipt.kind(),p.id(),p.price().currency(),p.price().units(),p.price().scale(),
                    p.points().units(),p.points().scale(),p.enabled()?1:0,at.toString());
        }

        @Override
        public Optional<RechargeOrder> orderById(String id) {
            return query("SELECT * FROM recharge_order WHERE id=?",SqlSession::order,id);
        }

        @Override
        public Optional<RechargeOrder> orderByRequest(String caller,String request) {
            return query("SELECT * FROM recharge_order WHERE caller=? AND request_id=?",SqlSession::order,caller,request);
        }

        @Override
        public void insertOrder(String caller,String request,RechargeOrder o) {
            mutate("""
                INSERT INTO recharge_order(id,caller,request_id,package_id,currency,money_units,money_scale,
                point_units,point_scale,owner_type,owner_id,account_id,created_at,expires_at,cancelled_at)
                VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """,o.id(),caller,request,o.packageId(),o.price().currency(),o.price().units(),o.price().scale(),
                    o.points().units(),o.points().scale(),o.beneficiary().type(),o.beneficiary().id(),o.accountId(),
                    o.createdAt().toString(),o.expiresAt().toString(),null);
        }

        @Override
        public void cancelOrder(RechargeOrder o) {
            mutate("UPDATE recharge_order SET cancelled_at=? WHERE id=? AND cancelled_at IS NULL",
                    o.cancelledAt().toString(),o.id());
        }
    }
}
