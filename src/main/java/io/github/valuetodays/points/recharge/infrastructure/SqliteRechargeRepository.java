package io.github.valuetodays.points.recharge.infrastructure;

import io.github.valuetodays.points.domain.OwnerRef;
import io.github.valuetodays.points.domain.Quantity;
import io.github.valuetodays.points.recharge.application.RechargeRepository;
import io.github.valuetodays.points.recharge.application.PurchaseWork;
import io.github.valuetodays.points.recharge.application.PurchaseReversal;
import io.github.valuetodays.points.application.Correction;
import io.github.valuetodays.points.recharge.domain.*;
import java.nio.file.Path;
import java.sql.*;
import java.time.Instant;
import java.util.Objects;
import java.util.ArrayList;
import java.util.List;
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
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS recharge_payment (
                        payment_id TEXT PRIMARY KEY NOT NULL, order_id TEXT NOT NULL,
                        currency TEXT NOT NULL, money_units INTEGER NOT NULL CHECK(money_units>0),
                        money_scale INTEGER NOT NULL CHECK(money_scale BETWEEN 0 AND 18),
                        occurred_at TEXT NOT NULL, received_at TEXT NOT NULL,
                        outcome TEXT NOT NULL CHECK(outcome IN ('ACCEPTED','UNKNOWN_ORDER','AMOUNT_MISMATCH','OUTSIDE_WINDOW','SECOND_PAYMENT')),
                        first_payment INTEGER NOT NULL CHECK(first_payment IN (0,1)),
                        CHECK(first_payment=0 OR outcome='ACCEPTED')
                    ) STRICT
                    """);
                st.executeUpdate("""
                    CREATE UNIQUE INDEX IF NOT EXISTS recharge_one_accepted_payment
                    ON recharge_payment(order_id) WHERE outcome='ACCEPTED'
                    """);
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS recharge_payment_message (
                        source TEXT NOT NULL, message_id TEXT NOT NULL,
                        payment_id TEXT NOT NULL REFERENCES recharge_payment(payment_id),
                        PRIMARY KEY(source,message_id)
                    ) STRICT
                    """);
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS recharge_refund (
                        refund_id TEXT PRIMARY KEY NOT NULL, payment_id TEXT NOT NULL,
                        currency TEXT NOT NULL, money_units INTEGER NOT NULL CHECK(money_units>0),
                        money_scale INTEGER NOT NULL CHECK(money_scale BETWEEN 0 AND 18),
                        occurred_at TEXT NOT NULL, received_at TEXT NOT NULL,
                        outcome TEXT NOT NULL CHECK(outcome IN ('WAITING_PAYMENT','MATCHED','AMOUNT_MISMATCH',
                            'ORIGINAL_PAYMENT_NOT_ACCEPTED','OUTSIDE_WINDOW','SECOND_REFUND'))
                    ) STRICT
                    """);
                st.executeUpdate("""
                    CREATE UNIQUE INDEX IF NOT EXISTS recharge_one_matched_refund
                    ON recharge_refund(payment_id) WHERE outcome='MATCHED'
                    """);
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS recharge_refund_message (
                        source TEXT NOT NULL, message_id TEXT NOT NULL,
                        refund_id TEXT NOT NULL REFERENCES recharge_refund(refund_id),
                        PRIMARY KEY(source,message_id)
                    ) STRICT
                    """);
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS recharge_refund_fence (
                        refund_id TEXT PRIMARY KEY NOT NULL REFERENCES recharge_refund(refund_id)
                    ) STRICT
                    """);
                // A pre-RCH-03 database has immutable accepted payments but no purchase table.
                boolean newPurchaseTable;
                try (var rows=st.executeQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name='recharge_purchase'")) {
                    newPurchaseTable=!rows.next();
                }
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS recharge_purchase (
                        payment_id TEXT PRIMARY KEY NOT NULL REFERENCES recharge_payment(payment_id),
                        request_id TEXT NOT NULL UNIQUE, account_id TEXT NOT NULL,
                        point_units INTEGER NOT NULL CHECK(point_units>0),
                        point_scale INTEGER NOT NULL CHECK(point_scale BETWEEN 0 AND 18),
                        state TEXT NOT NULL CHECK(state IN ('PENDING','UNKNOWN','SUCCEEDED')),
                        grant_id TEXT, batch_id TEXT,
                        CHECK((state='SUCCEEDED' AND grant_id IS NOT NULL AND batch_id IS NOT NULL)
                              OR (state!='SUCCEEDED' AND grant_id IS NULL AND batch_id IS NULL))
                    ) STRICT
                    """);
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS recharge_purchase_tracking (
                        payment_id TEXT PRIMARY KEY NOT NULL REFERENCES recharge_purchase(payment_id)
                    ) STRICT
                    """);
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS recharge_purchase_attempt (
                        payment_id TEXT NOT NULL REFERENCES recharge_purchase(payment_id),
                        attempt_id TEXT NOT NULL, PRIMARY KEY(payment_id,attempt_id)
                    ) STRICT
                    """);
                st.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS recharge_purchase_reversal (
                        refund_id TEXT PRIMARY KEY NOT NULL REFERENCES recharge_refund(refund_id),
                        payment_id TEXT NOT NULL UNIQUE REFERENCES recharge_purchase(payment_id),
                        state TEXT NOT NULL CHECK(state IN ('WAIT_EXECUTION','NOT_GRANTED','WAIT_COORDINATION','REVOKED')),
                        receipt_id TEXT UNIQUE, batch_id TEXT,
                        available INTEGER, pending INTEGER, frozen INTEGER, consumed INTEGER, expired INTEGER, revoked INTEGER,
                        CHECK((state='REVOKED')=(receipt_id IS NOT NULL)),
                        CHECK((state='WAIT_COORDINATION')=(batch_id IS NOT NULL)),
                        CHECK((state='WAIT_COORDINATION' AND available>=0 AND pending>=0 AND frozen>=0 AND consumed>=0
                         AND expired>=0 AND revoked>=0 AND available IS NOT NULL AND pending IS NOT NULL AND frozen IS NOT NULL
                         AND consumed IS NOT NULL AND expired IS NOT NULL AND revoked IS NOT NULL)
                         OR (state!='WAIT_COORDINATION' AND available IS NULL AND pending IS NULL AND frozen IS NULL AND consumed IS NULL
                         AND expired IS NULL AND revoked IS NULL))
                    ) STRICT
                    """);
                if (newPurchaseTable) {
                    st.executeUpdate("""
                        INSERT INTO recharge_purchase(payment_id,request_id,account_id,point_units,point_scale,state)
                        SELECT p.payment_id,'purchase:v1:'||p.payment_id,o.account_id,o.point_units,o.point_scale,'PENDING'
                        FROM recharge_payment p JOIN recharge_order o ON o.id=p.order_id WHERE p.outcome='ACCEPTED'
                        """);
                }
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
            String paid = row.getString("paid_at");
            return new RechargeOrder(row.getString("id"),row.getString("package_id"),price(row),points(row),
                    new OwnerRef(row.getString("owner_type"),row.getString("owner_id")),row.getString("account_id"),
                    Instant.parse(row.getString("created_at")),Instant.parse(row.getString("expires_at")),
                    cancelled == null ? null : Instant.parse(cancelled),paid == null ? null : Instant.parse(paid));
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

        private static final String ORDER_VIEW="""
                SELECT o.*,p.received_at AS paid_at FROM recharge_order o
                LEFT JOIN recharge_payment p ON p.order_id=o.id AND p.outcome='ACCEPTED'
                """;

        @Override
        public Optional<RechargeOrder> orderById(String id) {
            return query(ORDER_VIEW+" WHERE o.id=?",SqlSession::order,id);
        }

        @Override
        public Optional<RechargeOrder> orderByRequest(String caller,String request) {
            return query(ORDER_VIEW+" WHERE o.caller=? AND o.request_id=?",SqlSession::order,caller,request);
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
        private static PaymentReceipt payment(ResultSet row) throws SQLException {
            var fact=new PaymentFact(row.getString("payment_id"),row.getString("order_id"),price(row),
                    Instant.parse(row.getString("occurred_at")));
            return new PaymentReceipt(fact,PaymentReceipt.Outcome.valueOf(row.getString("outcome")),
                    Instant.parse(row.getString("received_at")),row.getInt("first_payment")==1);
        }

        @Override
        public Optional<PaymentReceipt> paymentById(String paymentId) {
            return query("SELECT * FROM recharge_payment WHERE payment_id=?",SqlSession::payment,paymentId);
        }

        @Override
        public Optional<PaymentReceipt> paymentByMessage(String source,String messageId) {
            return query("""
                SELECT p.* FROM recharge_payment p JOIN recharge_payment_message m
                ON p.payment_id=m.payment_id WHERE m.source=? AND m.message_id=?
                """,SqlSession::payment,source,messageId);
        }

        @Override
        public boolean hasAcceptedPayment(OwnerRef beneficiary) {
            return query("""
                SELECT 1 FROM recharge_payment p JOIN recharge_order o ON p.order_id=o.id
                WHERE p.outcome='ACCEPTED' AND o.owner_type=? AND o.owner_id=? LIMIT 1
                """,row -> true,beneficiary.type(),beneficiary.id()).isPresent();
        }

        @Override
        public void insertPayment(PaymentReceipt receipt) {
            var f=receipt.fact();
            mutate("""
                INSERT INTO recharge_payment(payment_id,order_id,currency,money_units,money_scale,
                    occurred_at,received_at,outcome,first_payment) VALUES(?,?,?,?,?,?,?,?,?)
                """,f.paymentId(),f.orderId(),f.amount().currency(),f.amount().units(),f.amount().scale(),
                    f.occurredAt().toString(),receipt.receivedAt().toString(),receipt.outcome().name(),receipt.first()?1:0);
        }

        @Override
        public void insertPaymentMessage(String source,String messageId,String paymentId) {
            mutate("INSERT INTO recharge_payment_message(source,message_id,payment_id) VALUES(?,?,?)",
                    source,messageId,paymentId);
        }
        private static RefundReceipt refund(ResultSet row) throws SQLException {
            var fact=new RefundFact(row.getString("refund_id"),row.getString("payment_id"),price(row),
                    Instant.parse(row.getString("occurred_at")));
            return new RefundReceipt(fact,RefundReceipt.Outcome.valueOf(row.getString("outcome")),
                    Instant.parse(row.getString("received_at")));
        }

        @Override
        public Optional<RefundReceipt> refundById(String refundId) {
            return query("SELECT * FROM recharge_refund WHERE refund_id=?",SqlSession::refund,refundId);
        }

        @Override
        public Optional<RefundReceipt> refundByMessage(String source,String messageId) {
            return query("""
                SELECT r.* FROM recharge_refund r JOIN recharge_refund_message m
                ON r.refund_id=m.refund_id WHERE m.source=? AND m.message_id=?
                """,SqlSession::refund,source,messageId);
        }

        @Override
        public boolean hasMatchedRefund(String paymentId) {
            return query("SELECT 1 FROM recharge_refund WHERE payment_id=? AND outcome='MATCHED'",
                    row->true,paymentId).isPresent();
        }

        @Override
        public List<RefundReceipt> waitingRefunds(String paymentId) {
            return refundsByPayment(paymentId).stream().filter(x->x.outcome()==RefundReceipt.Outcome.WAITING_PAYMENT).toList();
        }

        @Override
        public boolean refundFenceAcknowledged(String refundId) {
            return query("SELECT 1 FROM recharge_refund_fence WHERE refund_id=?",row->true,refundId).isPresent();
        }

        @Override
        public void acknowledgeRefundFence(String refundId) {
            mutate("INSERT INTO recharge_refund_fence(refund_id) VALUES(?)",refundId);
        }

        @Override
        public List<RefundReceipt> refundsByPayment(String paymentId) {
            try (var st=connection.prepareStatement("SELECT * FROM recharge_refund WHERE payment_id=? ORDER BY rowid")) {
                bind(st,paymentId);
                try (var rows=st.executeQuery()) {
                    var result=new ArrayList<RefundReceipt>();
                    while (rows.next()) {
                        result.add(refund(rows));
                    }
                    return List.copyOf(result);
                }
            } catch (SQLException e) {
                throw failure(e);
            }
        }

        @Override
        public void insertRefund(RefundReceipt receipt) {
            var f=receipt.fact();
            mutate("""
                INSERT INTO recharge_refund(refund_id,payment_id,currency,money_units,money_scale,
                    occurred_at,received_at,outcome) VALUES(?,?,?,?,?,?,?,?)
                """,f.refundId(),f.paymentId(),f.amount().currency(),f.amount().units(),f.amount().scale(),
                    f.occurredAt().toString(),receipt.receivedAt().toString(),receipt.outcome().name());
        }

        @Override
        public void insertRefundMessage(String source,String messageId,String refundId) {
            mutate("INSERT INTO recharge_refund_message(source,message_id,refund_id) VALUES(?,?,?)",source,messageId,refundId);
        }

        @Override
        public void resolveRefund(String refundId,RefundReceipt.Outcome outcome) {
            mutate("UPDATE recharge_refund SET outcome=? WHERE refund_id=? AND outcome='WAITING_PAYMENT'",outcome.name(),refundId);
        }

        @Override
        public Optional<PurchaseWork> purchaseByPayment(String paymentId) {
            return query("SELECT * FROM recharge_purchase WHERE payment_id=?",
                    row -> new PurchaseWork(row.getString("payment_id"),row.getString("request_id"),
                            row.getString("account_id"),points(row),PurchaseWork.State.valueOf(row.getString("state")),
                            row.getString("grant_id"),row.getString("batch_id")),paymentId);
        }

        @Override
        public void insertPurchase(PurchaseWork work) {
            mutate("""
                INSERT INTO recharge_purchase(payment_id,request_id,account_id,point_units,point_scale,state)
                VALUES(?,?,?,?,?,'PENDING')
                """,work.paymentId(),work.requestId(),work.accountId(),work.points().units(),work.points().scale());
        }

        @Override
        public void markPurchaseUnknown(String paymentId) {
            mutate("UPDATE recharge_purchase SET state='UNKNOWN' WHERE payment_id=? AND state='PENDING'",paymentId);
        }

        @Override
        public void trackPurchase(String paymentId) {
            mutate("INSERT INTO recharge_purchase_tracking(payment_id) VALUES(?)",paymentId);
        }

        @Override
        public void startPurchaseAttempt(String paymentId,String attemptId) {
            mutate("INSERT INTO recharge_purchase_attempt(payment_id,attempt_id) VALUES(?,?)",paymentId,attemptId);
        }

        @Override
        public void endPurchaseAttempt(String paymentId,String attemptId) {
            mutate("DELETE FROM recharge_purchase_attempt WHERE payment_id=? AND attempt_id=?",paymentId,attemptId);
        }

        @Override
        public boolean purchaseTracked(String paymentId) {
            return query("SELECT 1 FROM recharge_purchase_tracking WHERE payment_id=?",row->true,paymentId).isPresent();
        }

        @Override
        public boolean purchaseActive(String paymentId) {
            return query("SELECT 1 FROM recharge_purchase_attempt WHERE payment_id=? LIMIT 1",row->true,paymentId).isPresent();
        }

        @Override
        public Optional<PurchaseReversal> purchaseReversal(String refundId) {
            return query("""
                    SELECT r.*,p.point_units,p.point_scale FROM recharge_purchase_reversal r
                    JOIN recharge_purchase p ON r.payment_id=p.payment_id WHERE r.refund_id=?
                    """,row->{
                var requested=points(row);
                String batch=row.getString("batch_id");
                Correction.Shortfall shortage=null;
                if (batch!=null) {
                    int scale=requested.scale();
                    var current=new Correction.Revocable(batch,new Quantity(row.getLong("available"),scale),
                            new Quantity(row.getLong("pending"),scale),new Quantity(row.getLong("frozen"),scale),
                            new Quantity(row.getLong("consumed"),scale),new Quantity(row.getLong("expired"),scale),
                            new Quantity(row.getLong("revoked"),scale));
                    shortage=new Correction.Shortfall(batch,requested,current);
                }
                return new PurchaseReversal(row.getString("refund_id"),row.getString("payment_id"),requested,
                        PurchaseReversal.State.valueOf(row.getString("state")),row.getString("receipt_id"),shortage);
            },refundId);
        }

        @Override
        public void savePurchaseReversal(PurchaseReversal result) {
            var shortage=result.shortfall();
            var current=shortage==null?null:shortage.current();
            mutate("""
                INSERT INTO recharge_purchase_reversal(refund_id,payment_id,state,receipt_id,batch_id,
                    available,pending,frozen,consumed,expired,revoked) VALUES(?,?,?,?,?,?,?,?,?,?,?)
                ON CONFLICT(refund_id) DO UPDATE SET state=excluded.state,receipt_id=excluded.receipt_id,
                    batch_id=excluded.batch_id,available=excluded.available,pending=excluded.pending,frozen=excluded.frozen,
                    consumed=excluded.consumed,expired=excluded.expired,revoked=excluded.revoked
                """,result.refundId(),result.paymentId(),result.state().name(),result.receiptId(),
                    current==null?null:current.batchId(),
                    current==null?null:current.available().units(),current==null?null:current.pending().units(),
                    current==null?null:current.frozen().units(),current==null?null:current.consumed().units(),
                    current==null?null:current.expired().units(),current==null?null:current.revoked().units());
        }

        @Override
        public void completePurchase(String paymentId,String grantId,String batchId) {
            mutate("""
                UPDATE recharge_purchase SET state='SUCCEEDED',grant_id=?,batch_id=?
                WHERE payment_id=? AND state='UNKNOWN'
                """,grantId,batchId,paymentId);
        }
    }
}
