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
                        CREATE TABLE IF NOT EXISTS account_open (
                            id TEXT PRIMARY KEY NOT NULL,
                            caller TEXT NOT NULL, request_id TEXT NOT NULL,
                            account_id TEXT NOT NULL UNIQUE,
                            source_domain TEXT NOT NULL, source_type TEXT NOT NULL, source_reference TEXT NOT NULL,
                            occurred_at TEXT NOT NULL,
                            UNIQUE(caller,request_id), FOREIGN KEY(account_id) REFERENCES account(id)
                        ) STRICT
                        """);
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
                s.executeUpdate("CREATE UNIQUE INDEX IF NOT EXISTS grant_batch_identity_account_scale ON grant_batch(id,account_id,scale)");
                s.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS grant_scope (
                            batch_id TEXT NOT NULL, purpose TEXT NOT NULL,
                            PRIMARY KEY(batch_id,purpose),
                            FOREIGN KEY(batch_id) REFERENCES grant_batch(id)
                        ) STRICT
                        """);
                s.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS consumption_policy (
                            version TEXT PRIMARY KEY NOT NULL, default_rank INTEGER NOT NULL CHECK(default_rank >= 0)
                        ) STRICT
                        """);
                s.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS consumption_policy_rank (
                            version TEXT NOT NULL, nature TEXT NOT NULL, rank INTEGER NOT NULL CHECK(rank >= 0),
                            PRIMARY KEY(version,nature),
                            FOREIGN KEY(version) REFERENCES consumption_policy(version)
                        ) STRICT
                        """);
                s.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS consumption_tx (
                            id TEXT PRIMARY KEY NOT NULL, caller TEXT NOT NULL, request_id TEXT NOT NULL,
                            account_id TEXT NOT NULL, scale INTEGER NOT NULL, occurred_at TEXT NOT NULL,
                            units INTEGER NOT NULL CHECK(units > 0), purpose TEXT,
                            source_domain TEXT NOT NULL, source_type TEXT NOT NULL, source_reference TEXT NOT NULL,
                            policy_version TEXT NOT NULL, balance_after INTEGER NOT NULL CHECK(balance_after >= 0),
                            eligible_after INTEGER NOT NULL CHECK(eligible_after >= 0 AND eligible_after <= balance_after),
                            UNIQUE(caller,request_id), UNIQUE(id,account_id,scale),
                            FOREIGN KEY(account_id,scale) REFERENCES account(id,scale),
                            FOREIGN KEY(policy_version) REFERENCES consumption_policy(version)
                        ) STRICT
                        """);
                s.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS consumption_entry (
                            tx_id TEXT NOT NULL, batch_id TEXT NOT NULL, account_id TEXT NOT NULL, scale INTEGER NOT NULL,
                            ordinal INTEGER NOT NULL CHECK(ordinal >= 0), units INTEGER NOT NULL CHECK(units > 0),
                            PRIMARY KEY(tx_id,ordinal), UNIQUE(tx_id,batch_id),
                            FOREIGN KEY(tx_id,account_id,scale) REFERENCES consumption_tx(id,account_id,scale),
                            FOREIGN KEY(batch_id,account_id,scale) REFERENCES grant_batch(id,account_id,scale)
                        ) STRICT
                        """);
                s.executeUpdate("CREATE INDEX IF NOT EXISTS consumption_entry_batch ON consumption_entry(batch_id)");
                s.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS reservation (
                            id TEXT PRIMARY KEY NOT NULL, caller TEXT NOT NULL, request_id TEXT NOT NULL,
                            account_id TEXT NOT NULL, scale INTEGER NOT NULL, units INTEGER NOT NULL CHECK(units>0),
                            purpose TEXT, source_domain TEXT NOT NULL, source_type TEXT NOT NULL, source_reference TEXT NOT NULL,
                            deadline TEXT, occurred_at TEXT NOT NULL, policy_version TEXT NOT NULL,
                            available_after INTEGER NOT NULL CHECK(available_after>=0),
                            eligible_after INTEGER NOT NULL CHECK(eligible_after BETWEEN 0 AND available_after),
                            frozen_after INTEGER NOT NULL CHECK(frozen_after>=0),
                            UNIQUE(caller,request_id), UNIQUE(id,account_id,scale),
                            FOREIGN KEY(account_id,scale) REFERENCES account(id,scale),
                            FOREIGN KEY(policy_version) REFERENCES consumption_policy(version)
                        ) STRICT
                        """);
                s.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS reservation_allocation (
                            reservation_id TEXT NOT NULL, batch_id TEXT NOT NULL, account_id TEXT NOT NULL,
                            scale INTEGER NOT NULL, ordinal INTEGER NOT NULL CHECK(ordinal>=0), units INTEGER NOT NULL CHECK(units>0),
                            PRIMARY KEY(reservation_id,batch_id), UNIQUE(reservation_id,ordinal),
                            UNIQUE(reservation_id,batch_id,account_id,scale),
                            FOREIGN KEY(reservation_id,account_id,scale) REFERENCES reservation(id,account_id,scale),
                            FOREIGN KEY(batch_id,account_id,scale) REFERENCES grant_batch(id,account_id,scale)
                        ) STRICT
                        """);
                s.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS reservation_action (
                            id TEXT PRIMARY KEY NOT NULL, reservation_id TEXT NOT NULL, caller TEXT NOT NULL, request_id TEXT NOT NULL,
                            account_id TEXT NOT NULL, scale INTEGER NOT NULL, operation TEXT NOT NULL,
                            mode TEXT NOT NULL, units INTEGER NOT NULL CHECK(units>=0),
                            source_domain TEXT NOT NULL, source_type TEXT NOT NULL, source_reference TEXT NOT NULL,
                            occurred_at TEXT NOT NULL, policy_version TEXT NOT NULL,
                            available_after INTEGER NOT NULL CHECK(available_after>=0),
                            eligible_after INTEGER NOT NULL CHECK(eligible_after BETWEEN 0 AND available_after),
                            frozen_after INTEGER NOT NULL CHECK(frozen_after>=0),
                            settled_after INTEGER NOT NULL CHECK(settled_after>=0), released_after INTEGER NOT NULL CHECK(released_after>=0),
                            remaining_after INTEGER NOT NULL CHECK(remaining_after>=0),
                            CHECK((operation='RELEASE' AND mode='RELEASE' AND units>0)
                              OR (operation='SETTLE' AND (mode='FINAL' OR (mode='PARTIAL' AND units>0)))),
                            UNIQUE(operation,caller,request_id), UNIQUE(id,reservation_id,account_id,scale),
                            FOREIGN KEY(reservation_id,account_id,scale) REFERENCES reservation(id,account_id,scale),
                            FOREIGN KEY(policy_version) REFERENCES consumption_policy(version)
                        ) STRICT
                        """);
                s.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS reservation_effect (
                            action_id TEXT NOT NULL, reservation_id TEXT NOT NULL, batch_id TEXT NOT NULL, account_id TEXT NOT NULL,
                            scale INTEGER NOT NULL, ordinal INTEGER NOT NULL CHECK(ordinal>=0),
                            kind TEXT NOT NULL CHECK(kind IN ('SETTLE','RELEASE_AVAILABLE','RELEASE_EXPIRED')),
                            units INTEGER NOT NULL CHECK(units>0), PRIMARY KEY(action_id,ordinal),
                            FOREIGN KEY(action_id,reservation_id,account_id,scale)
                                REFERENCES reservation_action(id,reservation_id,account_id,scale),
                            FOREIGN KEY(reservation_id,batch_id,account_id,scale)
                                REFERENCES reservation_allocation(reservation_id,batch_id,account_id,scale)
                        ) STRICT
                        """);
                s.executeUpdate("CREATE INDEX IF NOT EXISTS reservation_allocation_batch ON reservation_allocation(batch_id)");
                s.executeUpdate("CREATE INDEX IF NOT EXISTS reservation_effect_batch ON reservation_effect(batch_id,kind)");
                s.executeUpdate("CREATE INDEX IF NOT EXISTS reservation_effect_allocation ON reservation_effect(reservation_id,batch_id,kind)");
                s.executeUpdate("CREATE UNIQUE INDEX IF NOT EXISTS reservation_action_identity_account_scale ON reservation_action(id,account_id,scale)");
                s.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS refund_tx (
                            id TEXT PRIMARY KEY NOT NULL, caller TEXT NOT NULL, request_id TEXT NOT NULL,
                            account_id TEXT NOT NULL, scale INTEGER NOT NULL, consumption_id TEXT, settlement_id TEXT,
                            units INTEGER NOT NULL CHECK(units>0),
                            source_domain TEXT NOT NULL, source_type TEXT NOT NULL, source_reference TEXT NOT NULL,
                            occurred_at TEXT NOT NULL, policy_version TEXT NOT NULL,
                            available_after INTEGER NOT NULL CHECK(available_after>=0),
                            pending_after INTEGER NOT NULL CHECK(pending_after>=0),
                            frozen_after INTEGER NOT NULL CHECK(frozen_after>=0),
                            refundable_after INTEGER NOT NULL CHECK(refundable_after>=0),
                            CHECK((consumption_id IS NULL)!=(settlement_id IS NULL)),
                            UNIQUE(caller,request_id), UNIQUE(id,account_id,scale),
                            FOREIGN KEY(consumption_id,account_id,scale) REFERENCES consumption_tx(id,account_id,scale),
                            FOREIGN KEY(settlement_id,account_id,scale) REFERENCES reservation_action(id,account_id,scale),
                            FOREIGN KEY(policy_version) REFERENCES consumption_policy(version)
                        ) STRICT
                        """);
                s.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS refund_entry (
                            tx_id TEXT NOT NULL, batch_id TEXT NOT NULL, account_id TEXT NOT NULL, scale INTEGER NOT NULL,
                            ordinal INTEGER NOT NULL CHECK(ordinal>=0), units INTEGER NOT NULL CHECK(units>0),
                            flow TEXT NOT NULL CHECK(flow IN ('AVAILABLE','EXPIRED')),
                            PRIMARY KEY(tx_id,ordinal), UNIQUE(tx_id,batch_id),
                            FOREIGN KEY(tx_id,account_id,scale) REFERENCES refund_tx(id,account_id,scale),
                            FOREIGN KEY(batch_id,account_id,scale) REFERENCES grant_batch(id,account_id,scale)
                        ) STRICT
                        """);
                s.executeUpdate("CREATE INDEX IF NOT EXISTS refund_consumption ON refund_tx(consumption_id)");
                s.executeUpdate("CREATE INDEX IF NOT EXISTS refund_settlement ON refund_tx(settlement_id)");
                s.executeUpdate("CREATE INDEX IF NOT EXISTS refund_entry_batch ON refund_entry(batch_id,flow)");
                s.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS revocation_tx (
                            id TEXT PRIMARY KEY NOT NULL, caller TEXT NOT NULL, request_id TEXT NOT NULL,
                            grant_id TEXT NOT NULL, account_id TEXT NOT NULL, scale INTEGER NOT NULL,
                            source_domain TEXT NOT NULL, source_type TEXT NOT NULL, source_reference TEXT NOT NULL,
                            occurred_at TEXT NOT NULL,
                            available_after INTEGER NOT NULL CHECK(available_after>=0),
                            pending_after INTEGER NOT NULL CHECK(pending_after>=0),
                            frozen_after INTEGER NOT NULL CHECK(frozen_after>=0),
                            UNIQUE(caller,request_id), UNIQUE(id,account_id,scale),
                            FOREIGN KEY(grant_id,account_id,scale) REFERENCES grant_tx(id,account_id,scale)
                        ) STRICT
                        """);
                s.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS revocation_entry (
                            tx_id TEXT NOT NULL, batch_id TEXT NOT NULL, account_id TEXT NOT NULL, scale INTEGER NOT NULL,
                            ordinal INTEGER NOT NULL CHECK(ordinal>=0), units INTEGER NOT NULL CHECK(units>0),
                            flow TEXT NOT NULL CHECK(flow IN ('PENDING_REVOKED','AVAILABLE_REVOKED')),
                            PRIMARY KEY(tx_id,ordinal), UNIQUE(tx_id,batch_id),
                            FOREIGN KEY(tx_id,account_id,scale) REFERENCES revocation_tx(id,account_id,scale),
                            FOREIGN KEY(batch_id,account_id,scale) REFERENCES grant_batch(id,account_id,scale)
                        ) STRICT
                        """);
                s.executeUpdate("CREATE INDEX IF NOT EXISTS revocation_entry_batch ON revocation_entry(batch_id)");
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

        @Override public Ledger.Facts ledgerFacts(String accountId) {
            return new SqliteLedgerReader(c).read(accountId);
        }

        @Override public Optional<PointsAccount> account(String id) {
            try (var p = c.prepareStatement("SELECT id,owner_type,owner_id,scale FROM account WHERE id=?")) {
                p.setString(1, id);
                try (var r = p.executeQuery()) {
                    if (!r.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(new PointsAccount(r.getString("id"),
                            new OwnerRef(r.getString("owner_type"), r.getString("owner_id")), r.getInt("scale"),
                            SqliteAccountState.load(c,id).status()));
                }
            } catch (SQLException ex) {
                throw new StorageException("Find grant account", ex);
            }
        }


        @Override public Optional<AccountLifecycle.OpenReceipt> accountOpen(String caller,String requestId) {
            return readOpening("WHERE o.caller=? AND o.request_id=?",caller,requestId);
        }

        @Override public Optional<AccountLifecycle.OpenReceipt> accountOpening(String accountId) {
            return readOpening("WHERE o.account_id=?",accountId);
        }

        private Optional<AccountLifecycle.OpenReceipt> readOpening(String filter,Object... args) {
            String sql="SELECT o.*,a.owner_type,a.owner_id,a.scale FROM account_open o JOIN account a ON a.id=o.account_id "+filter;
            try (var p=statement(sql,args); var r=p.executeQuery()) {
                if (!r.next()) {
                    return Optional.empty();
                }
                var request=new AccountLifecycle.Open(r.getString("caller"),r.getString("request_id"),r.getString("account_id"),
                        new OwnerRef(r.getString("owner_type"),r.getString("owner_id")),r.getInt("scale"),source(r));
                return Optional.of(new AccountLifecycle.OpenReceipt(r.getString("id"),request,Instant.parse(r.getString("occurred_at"))));
            } catch (SQLException ex) {
                throw new StorageException("Read account opening",ex);
            }
        }

        @Override public void appendAccountOpen(AccountLifecycle.OpenReceipt receipt) {
            var r=receipt.request();
            try {
                insert("INSERT INTO account(id,owner_type,owner_id,scale,status) VALUES(?,?,?,?,?)",
                        r.accountId(),r.owner().type(),r.owner().id(),r.scale(),AccountStatus.ACTIVE.name());
                insert("INSERT INTO account_open(id,caller,request_id,account_id,source_domain,source_type,source_reference,occurred_at) VALUES(?,?,?,?,?,?,?,?)",
                        receipt.id(),r.caller(),r.requestId(),r.accountId(),r.source().domain(),r.source().type(),r.source().reference(),receipt.occurredAt().toString());
            } catch (SQLException ex) {
                throw new StorageException("Append account opening",ex);
            }
        }


        @Override public Optional<AccountLifecycle.TransitionReceipt> accountTransition(String caller,String requestId) {
            try {
                return SqliteAccountState.find(c,caller,requestId);
            } catch(SQLException ex) {
                throw new StorageException("Read account transition",ex);
            }
        }

        @Override public List<AccountLifecycle.TransitionReceipt> accountHistory(String accountId) {
            try {
                return SqliteAccountState.load(c,accountId).history();
            } catch(SQLException ex) {
                throw new StorageException("Read account history",ex);
            }
        }

        @Override public void appendAccountTransition(AccountLifecycle.TransitionReceipt receipt) {
            try {
                SqliteAccountState.append(c,receipt);
            } catch(SQLException ex) {
                throw new StorageException("Append account transition",ex);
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
                            assets.stream().map(AssetView::window).toList(),
                            assets.stream().map(AssetView::scope).toList()));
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
                    SELECT b.*, t.occurred_at, v.requested_start, v.effective_at, v.expires_at,
                           COALESCE(e.registered_at,(SELECT a.occurred_at FROM reservation_effect re
                              JOIN reservation_action a ON a.id=re.action_id
                              WHERE re.batch_id=b.id AND re.kind='RELEASE_EXPIRED' ORDER BY a.rowid LIMIT 1),
                             (SELECT rt.occurred_at FROM refund_entry rf JOIN refund_tx rt ON rt.id=rf.tx_id
                              WHERE rf.batch_id=b.id AND rf.flow='EXPIRED' ORDER BY rt.rowid LIMIT 1)) AS registered_at,
                           COALESCE(x.units,0)+COALESCE((SELECT SUM(re.units) FROM reservation_effect re
                              WHERE re.batch_id=b.id AND re.kind='RELEASE_EXPIRED'),0)
                              +COALESCE((SELECT SUM(rf.units) FROM refund_entry rf WHERE rf.batch_id=b.id AND rf.flow='EXPIRED'),0) AS registered_units,
                           COALESCE((SELECT SUM(d.units-COALESCE((SELECT SUM(rf.units) FROM refund_entry rf
                               JOIN refund_tx rt ON rt.id=rf.tx_id WHERE rt.consumption_id=d.tx_id AND rf.batch_id=d.batch_id),0))
                               FROM consumption_entry d WHERE d.batch_id=b.id),0)
                              +COALESCE((SELECT SUM(re.units-COALESCE((SELECT SUM(rf.units) FROM refund_entry rf
                               JOIN refund_tx rt ON rt.id=rf.tx_id WHERE rt.settlement_id=re.action_id AND rf.batch_id=re.batch_id),0))
                                 FROM reservation_effect re WHERE re.batch_id=b.id AND re.kind='SETTLE'),0) AS consumed_units,
                           COALESCE((SELECT SUM(rv.units) FROM revocation_entry rv WHERE rv.batch_id=b.id),0) AS revoked_units,
                           COALESCE((SELECT SUM(ra.units-COALESCE((SELECT SUM(re.units) FROM reservation_effect re
                              WHERE re.reservation_id=ra.reservation_id AND re.batch_id=ra.batch_id),0))
                              FROM reservation_allocation ra WHERE ra.batch_id=b.id),0) AS frozen_units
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
                        assets.add(new AssetView(batch, new ValidityWindow(intent, effective), scope(batch.id()),
                                r.getString("grant_id"), Instant.parse(r.getString("occurred_at")), r.getInt("ordinal"),
                                new Quantity(r.getLong("consumed_units"), batch.originalQuantity().scale()),
                                time(r.getString("registered_at")),
                                new Quantity(r.getLong("registered_units"), batch.originalQuantity().scale()),
                                new Quantity(r.getLong("frozen_units"), batch.originalQuantity().scale()),
                                new Quantity(r.getLong("revoked_units"), batch.originalQuantity().scale())));
                    }
                    return List.copyOf(assets);
                }
            } catch (SQLException ex) {
                throw new StorageException("Query grant batches", ex);
            }
        }

        private UsageScope scope(String batchId) throws SQLException {
            try (var p = c.prepareStatement("SELECT purpose FROM grant_scope WHERE batch_id=?")) {
                p.setString(1, batchId);
                try (var r = p.executeQuery()) {
                    var codes = new ArrayList<String>();
                    while (r.next()) {
                        codes.add(r.getString(1));
                    }
                    return codes.isEmpty() ? UsageScope.ANY : UsageScope.only(codes);
                }
            }
        }

        @Override public Optional<ConsumptionReceipt> consumption(String caller, String requestId) {
            try (var p = c.prepareStatement("SELECT * FROM consumption_tx WHERE caller=? AND request_id=?")) {
                p.setString(1, caller);
                p.setString(2, requestId);
                try (var r = p.executeQuery()) {
                    if (!r.next()) {
                        return Optional.empty();
                    }
                    String id = r.getString("id");
                    int scale = r.getInt("scale");
                    var request = new ConsumptionRequest(caller, requestId, r.getString("account_id"),
                            new Quantity(r.getLong("units"), scale), r.getString("purpose"),
                            new SourceRef(r.getString("source_domain"), r.getString("source_type"), r.getString("source_reference")));
                    var allocations = new ArrayList<ConsumptionAllocation>();
                    try (var x = c.prepareStatement("SELECT batch_id,units,scale FROM consumption_entry WHERE tx_id=? ORDER BY ordinal")) {
                        x.setString(1, id);
                        try (var rows = x.executeQuery()) {
                            while (rows.next()) {
                                allocations.add(new ConsumptionAllocation(rows.getString("batch_id"),
                                        new Quantity(rows.getLong("units"), rows.getInt("scale"))));
                            }
                        }
                    }
                    return Optional.of(new ConsumptionReceipt(id, request,
                            Instant.parse(r.getString("occurred_at")), r.getString("policy_version"),
                            new Quantity(r.getLong("balance_after"), scale), new Quantity(r.getLong("eligible_after"), scale),
                            allocations));
                }
            } catch (SQLException ex) {
                throw new StorageException("Find consumption", ex);
            }
        }

        private PreparedStatement statement(String sql, Object... args) throws SQLException {
            var p = c.prepareStatement(sql);
            try {
                for (int i = 0; i < args.length; i++) {
                    p.setObject(i+1,args[i]);
                }
                return p;
            } catch (SQLException e) {
                p.close();
                throw e;
            }
        }

        private void insert(String sql, Object... args) throws SQLException {
            try (var p = statement(sql,args)) {
                p.executeUpdate();
            }
        }

        private Quantity quantity(ResultSet r, String column) throws SQLException {
            return new Quantity(r.getLong(column),r.getInt("scale"));
        }

        private SourceRef source(ResultSet r) throws SQLException {
            return new SourceRef(r.getString("source_domain"),r.getString("source_type"),r.getString("source_reference"));
        }

        private Reservation.FreezeReceipt readFreeze(ResultSet r) throws SQLException {
            var request = new Reservation.Freeze(r.getString("caller"),r.getString("request_id"),r.getString("account_id"),
                    quantity(r,"units"),r.getString("purpose"),source(r),time(r.getString("deadline")));
            String id = r.getString("id");
            var allocations = new ArrayList<ConsumptionAllocation>();
            try (var p = statement("SELECT * FROM reservation_allocation WHERE reservation_id=? ORDER BY ordinal",id);
                 var rows = p.executeQuery()) {
                while (rows.next()) {
                    allocations.add(new ConsumptionAllocation(rows.getString("batch_id"),quantity(rows,"units")));
                }
            }
            return new Reservation.FreezeReceipt(id,request,time(r.getString("occurred_at")),r.getString("policy_version"),
                    quantity(r,"available_after"),quantity(r,"eligible_after"),quantity(r,"frozen_after"),allocations);
        }

        @Override public Optional<Reservation.FreezeReceipt> freeze(String caller, String requestId) {
            try (var p = statement("SELECT * FROM reservation WHERE caller=? AND request_id=?",caller,requestId);
                 var r = p.executeQuery()) {
                return r.next() ? Optional.of(readFreeze(r)) : Optional.empty();
            } catch (SQLException e) {
                throw new StorageException("Find freeze",e);
            }
        }

        @Override public Optional<Reservation.Facts> reservation(String id) {
            try (var p = statement("SELECT * FROM reservation WHERE id=?",id); var r = p.executeQuery()) {
                if (!r.next()) {
                    return Optional.empty();
                }
                var freeze = readFreeze(r);
                var allocations = new ArrayList<Reservation.Allocation>();
                try (var q = statement("""
                        SELECT ra.*,
                          COALESCE((SELECT SUM(re.units) FROM reservation_effect re
                            WHERE re.reservation_id=ra.reservation_id AND re.batch_id=ra.batch_id AND re.kind='SETTLE'),0) settled,
                          COALESCE((SELECT SUM(re.units) FROM reservation_effect re
                            WHERE re.reservation_id=ra.reservation_id AND re.batch_id=ra.batch_id AND re.kind!='SETTLE'),0) released
                        FROM reservation_allocation ra WHERE ra.reservation_id=? ORDER BY ordinal
                        """,id); var rows = q.executeQuery()) {
                    while (rows.next()) {
                        allocations.add(new Reservation.Allocation(rows.getString("batch_id"),quantity(rows,"units"),
                                quantity(rows,"settled"),quantity(rows,"released")));
                    }
                }
                return Optional.of(new Reservation.Facts(freeze,allocations));
            } catch (SQLException e) {
                throw new StorageException("Find reservation",e);
            }
        }

        @Override public Optional<Reservation.ActionReceipt> action(String operation, String caller, String requestId) {
            try (var p = statement("SELECT * FROM reservation_action WHERE operation=? AND caller=? AND request_id=?",
                    operation,caller,requestId); var r = p.executeQuery()) {
                if (!r.next()) {
                    return Optional.empty();
                }
                String id = r.getString("id");
                var request = new Reservation.Action(caller,requestId,r.getString("account_id"),r.getString("reservation_id"),
                        quantity(r,"units"),source(r),Reservation.Mode.valueOf(r.getString("mode")));
                var effects = new ArrayList<Reservation.Effect>();
                try (var q = statement("SELECT * FROM reservation_effect WHERE action_id=? ORDER BY ordinal",id);
                     var rows = q.executeQuery()) {
                    while (rows.next()) {
                        effects.add(new Reservation.Effect(rows.getString("batch_id"),quantity(rows,"units"),
                                Reservation.EffectKind.valueOf(rows.getString("kind"))));
                    }
                }
                return Optional.of(new Reservation.ActionReceipt(id,request,time(r.getString("occurred_at")),
                        r.getString("policy_version"),quantity(r,"available_after"),quantity(r,"eligible_after"),
                        quantity(r,"frozen_after"),quantity(r,"settled_after"),quantity(r,"released_after"),
                        quantity(r,"remaining_after"),effects));
            } catch (SQLException e) {
                throw new StorageException("Find reservation action",e);
            }
        }

        @Override public void appendFreeze(Reservation.FreezeReceipt receipt, DeductionPolicy policy) {
            var r = receipt.request();
            try {
                registerPolicy(policy);
                insert("INSERT INTO reservation VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                        receipt.id(),r.caller(),r.requestId(),r.accountId(),r.quantity().scale(),r.quantity().units(),
                        r.purpose(),r.source().domain(),r.source().type(),r.source().reference(),
                        r.deadline()==null ? null : r.deadline().toString(),receipt.occurredAt().toString(),receipt.policyVersion(),
                        receipt.availableAfter().units(),receipt.eligibleAfter().units(),receipt.frozenAfter().units());
                int ordinal = 0;
                for (var a : receipt.allocations()) {
                    insert("INSERT INTO reservation_allocation VALUES (?,?,?,?,?,?)",
                            receipt.id(),a.batchId(),r.accountId(),r.quantity().scale(),ordinal++,a.quantity().units());
                }
            } catch (SQLException e) {
                throw new StorageException("Append freeze",e);
            }
        }

        @Override public void appendAction(Reservation.ActionReceipt receipt) {
            var r = receipt.request();
            try {
                insert("INSERT INTO reservation_action VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                        receipt.id(),r.reservationId(),r.caller(),r.requestId(),r.accountId(),r.quantity().scale(),
                        r.operation(),r.mode().name(),r.quantity().units(),r.source().domain(),r.source().type(),r.source().reference(),
                        receipt.occurredAt().toString(),receipt.policyVersion(),receipt.availableAfter().units(),
                        receipt.eligibleAfter().units(),receipt.frozenAfter().units(),receipt.settledAfter().units(),
                        receipt.releasedAfter().units(),receipt.remainingAfter().units());
                int ordinal = 0;
                for (var e : receipt.effects()) {
                    insert("INSERT INTO reservation_effect VALUES (?,?,?,?,?,?,?,?)",
                            receipt.id(),r.reservationId(),e.batchId(),r.accountId(),r.quantity().scale(),ordinal++,e.kind().name(),e.quantity().units());
                }
            } catch (SQLException e) {
                throw new StorageException("Append reservation action",e);
            }
        }

        @Override public Optional<GrantReceipt> grantById(String id) {
            try (var p=statement("SELECT caller,request_id FROM grant_tx WHERE id=?",id);
                 var r=p.executeQuery()) {
                return r.next() ? grant(r.getString("caller"),r.getString("request_id")) : Optional.empty();
            } catch (SQLException e) {
                throw new StorageException("Find original grant",e);
            }
        }

        @Override public Optional<Correction.Refundable> refundable(Correction.OriginalKind kind,String id) {
            Objects.requireNonNull(kind);
            boolean direct=kind==Correction.OriginalKind.CONSUMPTION;
            String header=direct ? "SELECT * FROM consumption_tx WHERE id=?"
                    : "SELECT * FROM reservation_action WHERE id=? AND operation='SETTLE' AND units>0";
            String allocations=direct ? """
                    SELECT d.batch_id,d.units,d.scale,
                        COALESCE((SELECT SUM(rf.units) FROM refund_entry rf JOIN refund_tx rt ON rt.id=rf.tx_id
                         WHERE rt.consumption_id=d.tx_id AND rf.batch_id=d.batch_id),0) refunded
                    FROM consumption_entry d WHERE d.tx_id=? ORDER BY d.ordinal
                    """ : """
                    SELECT d.batch_id,d.units,d.scale,
                        COALESCE((SELECT SUM(rf.units) FROM refund_entry rf JOIN refund_tx rt ON rt.id=rf.tx_id
                         WHERE rt.settlement_id=d.action_id AND rf.batch_id=d.batch_id),0) refunded
                    FROM reservation_effect d WHERE d.action_id=? AND d.kind='SETTLE' ORDER BY d.ordinal
                    """;
            try (var p=statement(header,id);var r=p.executeQuery()) {
                if (!r.next()) {
                    return Optional.empty();
                }
                var entries=new ArrayList<Correction.RefundAllocation>();
                try (var q=statement(allocations,id);var rows=q.executeQuery()) {
                    while (rows.next()) {
                        entries.add(new Correction.RefundAllocation(rows.getString("batch_id"),quantity(rows,"units"),quantity(rows,"refunded")));
                    }
                }
                return Optional.of(new Correction.Refundable(kind,id,r.getString("caller"),r.getString("account_id"),
                        r.getString("policy_version"),r.getInt("scale"),entries));
            } catch (SQLException e) {
                throw new StorageException("Find refundable original",e);
            }
        }

        private List<Correction.Effect> effects(String sql,String id) throws SQLException {
            var effects=new ArrayList<Correction.Effect>();
            try (var p=statement(sql,id);var r=p.executeQuery()) {
                while (r.next()) {
                    effects.add(new Correction.Effect(r.getString("batch_id"),quantity(r,"units"),
                            Correction.Flow.valueOf(r.getString("flow"))));
                }
            }
            return List.copyOf(effects);
        }

        @Override public Optional<Correction.RefundReceipt> refund(String caller,String requestId) {
            try (var p=statement("SELECT * FROM refund_tx WHERE caller=? AND request_id=?",caller,requestId);
                 var r=p.executeQuery()) {
                if (!r.next()) {
                    return Optional.empty();
                }
                String direct=r.getString("consumption_id");
                String id=r.getString("id");
                var request=new Correction.Refund(caller,requestId,r.getString("account_id"),
                        direct!=null ? Correction.OriginalKind.CONSUMPTION : Correction.OriginalKind.SETTLEMENT,
                        direct!=null ? direct : r.getString("settlement_id"),quantity(r,"units"),source(r));
                return Optional.of(new Correction.RefundReceipt(id,request,time(r.getString("occurred_at")),
                        r.getString("policy_version"),quantity(r,"available_after"),quantity(r,"pending_after"),
                        quantity(r,"frozen_after"),quantity(r,"refundable_after"),
                        effects("SELECT * FROM refund_entry WHERE tx_id=? ORDER BY ordinal",id)));
            } catch (SQLException e) {
                throw new StorageException("Find refund",e);
            }
        }

        @Override public Optional<Correction.RevokeReceipt> revocation(String caller,String requestId) {
            try (var p=statement("SELECT * FROM revocation_tx WHERE caller=? AND request_id=?",caller,requestId);
                 var r=p.executeQuery()) {
                if (!r.next()) {
                    return Optional.empty();
                }
                String id=r.getString("id");
                var effects=effects("SELECT * FROM revocation_entry WHERE tx_id=? ORDER BY ordinal",id);
                var request=new Correction.Revoke(caller,requestId,r.getString("account_id"),r.getString("grant_id"),
                        effects.stream().map(e->new ConsumptionAllocation(e.batchId(),e.quantity())).toList(),source(r));
                return Optional.of(new Correction.RevokeReceipt(id,request,time(r.getString("occurred_at")),
                        quantity(r,"available_after"),quantity(r,"pending_after"),quantity(r,"frozen_after"),effects));
            } catch (SQLException e) {
                throw new StorageException("Find revocation",e);
            }
        }

        @Override public void appendRefund(Correction.RefundReceipt receipt) {
            var r=receipt.request();
            boolean direct=r.originalKind()==Correction.OriginalKind.CONSUMPTION;
            try {
                insert("INSERT INTO refund_tx VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                        receipt.id(),r.caller(),r.requestId(),r.accountId(),r.quantity().scale(),
                        direct?r.originalId():null,direct?null:r.originalId(),r.quantity().units(),
                        r.source().domain(),r.source().type(),r.source().reference(),receipt.occurredAt().toString(),
                        receipt.policyVersion(),receipt.availableAfter().units(),receipt.pendingAfter().units(),
                        receipt.frozenAfter().units(),receipt.refundableAfter().units());
                int ordinal=0;
                for (var e : receipt.effects()) {
                    insert("INSERT INTO refund_entry VALUES (?,?,?,?,?,?,?)",receipt.id(),e.batchId(),r.accountId(),
                            e.quantity().scale(),ordinal++,e.quantity().units(),e.flow().name());
                }
            } catch (SQLException e) {
                throw new StorageException("Append refund",e);
            }
        }

        @Override public void appendRevocation(Correction.RevokeReceipt receipt) {
            var r=receipt.request();
            try {
                insert("INSERT INTO revocation_tx VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",receipt.id(),r.caller(),r.requestId(),
                        r.grantId(),r.accountId(),receipt.availableAfter().scale(),r.source().domain(),r.source().type(),
                        r.source().reference(),receipt.occurredAt().toString(),receipt.availableAfter().units(),
                        receipt.pendingAfter().units(),receipt.frozenAfter().units());
                int ordinal=0;
                for (var e : receipt.effects()) {
                    insert("INSERT INTO revocation_entry VALUES (?,?,?,?,?,?,?)",receipt.id(),e.batchId(),r.accountId(),
                            e.quantity().scale(),ordinal++,e.quantity().units(),e.flow().name());
                }
            } catch (SQLException e) {
                throw new StorageException("Append revocation",e);
            }
        }

        /** A version identifies exactly one immutable definition within this ledger. */
        private void registerPolicy(DeductionPolicy policy) throws SQLException {
            try (var p = c.prepareStatement("SELECT default_rank FROM consumption_policy WHERE version=?")) {
                p.setString(1, policy.version());
                try (var r = p.executeQuery()) {
                    if (r.next()) {
                        var ranks = new HashMap<String, Integer>();
                        try (var q = c.prepareStatement("SELECT nature,rank FROM consumption_policy_rank WHERE version=?")) {
                            q.setString(1, policy.version());
                            try (var rr = q.executeQuery()) {
                                while (rr.next()) {
                                    ranks.put(rr.getString("nature"), rr.getInt("rank"));
                                }
                            }
                        }
                        if (r.getInt("default_rank") != policy.defaultRank() || !ranks.equals(policy.ranks())) {
                            throw new DomainException("POLICY_VERSION_CONFLICT");
                        }
                        return;
                    }
                }
            }
            try (var p = c.prepareStatement("INSERT INTO consumption_policy VALUES (?,?)")) {
                p.setString(1, policy.version());
                p.setInt(2, policy.defaultRank());
                p.executeUpdate();
            }
            for (var e : policy.ranks().entrySet()) {
                try (var p = c.prepareStatement("INSERT INTO consumption_policy_rank VALUES (?,?,?)")) {
                    p.setString(1, policy.version());
                    p.setString(2, e.getKey());
                    p.setInt(3, e.getValue());
                    p.executeUpdate();
                }
            }
        }

        @Override public void appendConsumption(ConsumptionReceipt receipt, DeductionPolicy policy) {
            if (!receipt.policyVersion().equals(policy.version())) {
                throw new DomainException("POLICY_VERSION_CONFLICT");
            }
            var request = receipt.request();
            try {
                registerPolicy(policy);
                try (var p = c.prepareStatement("INSERT INTO consumption_tx VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
                    p.setString(1, receipt.id());
                    p.setString(2, request.caller());
                    p.setString(3, request.requestId());
                    p.setString(4, request.accountId());
                    p.setInt(5, request.quantity().scale());
                    p.setString(6, receipt.occurredAt().toString());
                    p.setLong(7, request.quantity().units());
                    p.setString(8, request.purpose());
                    p.setString(9, request.source().domain());
                    p.setString(10, request.source().type());
                    p.setString(11, request.source().reference());
                    p.setString(12, receipt.policyVersion());
                    p.setLong(13, receipt.balanceAfter().units());
                    p.setLong(14, receipt.eligibleAfter().units());
                    p.executeUpdate();
                }
                int ordinal = 0;
                for (var a : receipt.allocations()) {
                    try (var p = c.prepareStatement("INSERT INTO consumption_entry VALUES (?,?,?,?,?,?)")) {
                        p.setString(1, receipt.id());
                        p.setString(2, a.batchId());
                        p.setString(3, request.accountId());
                        p.setInt(4, a.quantity().scale());
                        p.setInt(5, ordinal++);
                        p.setLong(6, a.quantity().units());
                        p.executeUpdate();
                    }
                }
            } catch (SQLException ex) {
                throw new StorageException("Append consumption and allocations", ex);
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
                    var scope = receipt.scopes().get(ordinal);
                    var window = receipt.windows().get(ordinal++);
                    for (String purpose : scope.purposes()) {
                        try (var st = c.prepareStatement("INSERT INTO grant_scope VALUES (?,?)")) {
                            st.setString(1, b.id());
                            st.setString(2, purpose);
                            st.executeUpdate();
                        }
                    }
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
