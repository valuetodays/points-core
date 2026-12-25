package io.github.valuetodays.points.recharge.application;

import io.github.valuetodays.points.recharge.domain.*;
import io.github.valuetodays.points.recharge.infrastructure.SqliteRechargeRepository;
import io.github.valuetodays.points.application.AccountLifecycle;
import io.github.valuetodays.points.application.AccountService;
import io.github.valuetodays.points.infrastructure.SqliteGrantStore;
import io.github.valuetodays.points.domain.SourceRef;
import io.github.valuetodays.points.domain.OwnerRef;
import io.github.valuetodays.points.domain.Quantity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class PersistentRechargeTest {
    @TempDir Path temp;
    private static final Instant T = Instant.EPOCH;
    private static final OwnerRef OWNER = new OwnerRef("user", "u");
    private static final Money PRICE = new Money("CNY", 10000, 2);
    private static final Quantity POINTS = new Quantity(1000, 0);

    private Path db() { return temp.resolve("recharge.db"); }
    private AccountService accounts(Instant at) {
        return new AccountService(new SqliteGrantStore(temp.resolve("core.db")),Clock.fixed(at,ZoneOffset.UTC));
    }
    private RechargeService service(Instant at) {
        return new RechargeService(new SqliteRechargeRepository(db()), "CNY", 2,
                Duration.ofMinutes(30), Clock.fixed(at, ZoneOffset.UTC),accounts(at),new RechargeAuthorization() {
                    @Override public boolean managePackage(String caller,String id) { return "ops".equals(caller); }
                    @Override public boolean order(String caller,String id,OwnerRef owner,String account,OrderAction action) {
                        return "user-app".equals(caller);
                    }
                });
    }
    private RechargeOrder create(RechargeService s, String request, String order) {
        return s.createOrder("user-app", request, order, "p", OWNER, "a");
    }
    private void setup() {
        accounts(T).open(new AccountLifecycle.Open("fixture","open-a","a",OWNER,0,new SourceRef("test","fixture","recharge")));
        service(T).createPackage("ops", "p1", "p", PRICE, POINTS);
    }
    private void sql(String statement) throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + db());
             var st = connection.createStatement()) {
            st.executeUpdate(statement);
        }
    }
    private long count(String table) throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + db());
             var st = connection.createStatement();
             var rows = st.executeQuery("SELECT COUNT(*) FROM " + table)) {
            assertTrue(rows.next());
            return rows.getLong(1);
        }
    }

    @Test void snapshotsSurviveRevisionDisableAndReopen() {
        setup();
        var first = create(service(T), "q1", "o1");
        service(T).revisePackage("ops","r1","p",new Money("CNY",20000,2),new Quantity(800,0));
        var second = create(service(T.plusSeconds(1)), "q2", "o2");
        service(T).setPackageEnabled("ops","d1","p",false);
        var reopened = service(T.plusSeconds(2));
        assertEquals(first, reopened.order("user-app","o1"));
        assertEquals(second, reopened.order("user-app","o2"));
        assertEquals(PRICE, first.price());
        assertEquals(POINTS, first.points());
        assertEquals(20000, second.price().units());
        assertEquals(800, second.points().units());
        assertEquals("PACKAGE_DISABLED", assertThrows(RechargeException.class,
                () -> create(reopened,"q3","o3")).code());
    }

    @Test void creationReplayDoesNotRepriceExtendOrRequireEnabled() {
        setup();
        var first = create(service(T), "q1", "o1");
        service(T.plusSeconds(5)).setPackageEnabled("ops","d1","p",false);
        var later = service(T.plusSeconds(3600));
        assertEquals(first, create(later, "q1", "o1"));
        assertEquals(T.plusSeconds(1800), later.order("user-app","o1").expiresAt());
        assertEquals(RechargeOrder.Status.EXPIRED, later.order("user-app","o1").statusAt(T.plusSeconds(3600)));
    }

    @Test void cancellationAndCreationReplayKeepFirstCancellation() {
        setup();
        create(service(T),"q1","o1");
        var cancelled = service(T.plusSeconds(12)).cancelOrder("user-app","o1");
        assertEquals(cancelled, service(T.plusSeconds(3600)).cancelOrder("user-app","o1"));
        assertEquals(cancelled, create(service(T.plusSeconds(3600)), "q1","o1"));
        assertEquals(T.plusSeconds(12), cancelled.cancelledAt());
    }

    @Test void conflictingIdentityRejectedWithoutAnotherOrder() throws Exception {
        setup();
        create(service(T),"q1","o1");
        var s = service(T);
        assertEquals("IDEMPOTENCY_CONFLICT", assertThrows(RechargeException.class,
                () -> create(s,"q1","different")).code());
        assertEquals("IDEMPOTENCY_CONFLICT", assertThrows(RechargeException.class,
                () -> s.createOrder("user-app","q1","o1","p",OWNER,"b")).code());
        assertEquals("IDEMPOTENCY_CONFLICT", assertThrows(RechargeException.class,
                () -> s.createOrder("user-app","q1","o1","p",new OwnerRef("user","other"),"a")).code());
        assertEquals("ORDER_EXISTS", assertThrows(RechargeException.class,
                () -> create(s,"q2","o1")).code());
        assertEquals(1, count("recharge_order"));
    }

    @Test void managementReplayReturnsOriginalAndCannotReapplyOldMutation() {
        setup();
        var revised = service(T).revisePackage("ops","r1","p",new Money("CNY",20000,2),POINTS);
        var disabled = service(T).setPackageEnabled("ops","d1","p",false);
        assertEquals(revised, service(T).revisePackage("ops","r1","p",new Money("CNY",20000,2),POINTS));
        assertEquals(disabled, service(T).packageById("ops","p"));
        assertEquals("IDEMPOTENCY_CONFLICT", assertThrows(RechargeException.class,
                () -> service(T).setPackageEnabled("ops","r1","p",true)).code());
        assertEquals("IDEMPOTENCY_CONFLICT", assertThrows(RechargeException.class,
                () -> service(T).revisePackage("ops","r1","p",PRICE,POINTS)).code());
    }

    @Test void operationAndPackageWriteRollBackTogether() throws Exception {
        setup();
        sql("CREATE TRIGGER fail_receipt BEFORE INSERT ON recharge_package_operation BEGIN SELECT RAISE(ABORT,'test fault'); END");
        assertThrows(IllegalStateException.class, () -> service(T).revisePackage("ops","r1","p",new Money("CNY",20000,2),POINTS));
        assertEquals(PRICE, service(T).packageById("ops","p").price());
        assertEquals(1, count("recharge_package_operation"));
        sql("DROP TRIGGER fail_receipt");
        assertEquals(20000, service(T).revisePackage("ops","r1","p",new Money("CNY",20000,2),POINTS).price().units());
    }

    @Test void failedOrderInsertDoesNotClaimRequest() throws Exception {
        setup();
        sql("CREATE TRIGGER fail_order BEFORE INSERT ON recharge_order BEGIN SELECT RAISE(ABORT,'test fault'); END");
        assertThrows(IllegalStateException.class, () -> create(service(T),"q1","o1"));
        assertEquals(0, count("recharge_order"));
        sql("DROP TRIGGER fail_order");
        assertEquals("o1", create(service(T),"q1","o1").id());
        assertEquals(1, count("recharge_order"));
    }

    @Test void independentConnectionsReplayExactlyOneOrder() throws Exception {
        setup();
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(6)) {
            var tasks = new java.util.ArrayList<Future<RechargeOrder>>();
            for (int i=0;i<6;i++) {
                var s = service(T);
                tasks.add(pool.submit(() -> { start.await(); return create(s,"q1","o1"); }));
            }
            start.countDown();
            var first = tasks.getFirst().get(15, TimeUnit.SECONDS);
            for (var task:tasks) {
                assertEquals(first, task.get(15, TimeUnit.SECONDS));
            }
        }
        assertEquals(1,count("recharge_order"));
    }

    @Test void concurrentDifferentPayloadsCannotBothWin() throws Exception {
        setup();
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var one = service(T);
            var two = service(T);
            var a = pool.submit(() -> { start.await(); return outcome(one,"o1"); });
            var b = pool.submit(() -> { start.await(); return outcome(two,"o2"); });
            start.countDown();
            var actual = java.util.List.of(a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS));
            assertEquals(1, actual.stream().filter("IDEMPOTENCY_CONFLICT"::equals).count());
            assertEquals(1, actual.stream().filter("CREATED"::equals).count());
        }
        assertEquals(1,count("recharge_order"));
    }

    private String outcome(RechargeService s,String id) {
        try {
            create(s,"q1",id);
            return "CREATED";
        } catch (RechargeException e) {
            return e.code();
        }
    }
}
