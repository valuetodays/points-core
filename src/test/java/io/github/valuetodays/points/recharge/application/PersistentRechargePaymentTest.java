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

class PersistentRechargePaymentTest {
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

    private RechargePaymentService payments(Instant at) {
        return new RechargePaymentService(new SqliteRechargeRepository(db()),Clock.fixed(at,ZoneOffset.UTC),
                "trusted"::equals);
    }
    private PaymentFact fact(String id,String order,Money price,long seconds) {
        return new PaymentFact(id,order,price,T.plusSeconds(seconds));
    }
    private PaymentReceipt pay(String message,PaymentFact fact,long received) {
        return payments(T.plusSeconds(received)).confirm("trusted",message,fact);
    }
    private void order(String id) {
        create(service(T),id,id);
    }
    @Test void exactPaymentConfirmedAndCancellationForbidden() throws Exception {
        setup();
        order("o1");
        var receipt=pay("m1",fact("p1","o1",PRICE,10),20);
        assertEquals(PaymentReceipt.Outcome.ACCEPTED,receipt.outcome());
        assertTrue(receipt.first());
        assertEquals(T.plusSeconds(20),receipt.receivedAt());
        var order=service(T.plusSeconds(20)).order("user-app","o1");
        assertEquals(RechargeOrder.Status.PAID,order.statusAt(T.plusSeconds(20)));
        assertEquals(T.plusSeconds(20),order.paidAt());
        assertEquals("ORDER_NOT_WAITING",assertThrows(RechargeException.class,
                () -> service(T.plusSeconds(21)).cancelOrder("user-app","o1")).code());
        assertEquals(1,count("recharge_payment"));
        var core=new io.github.valuetodays.points.application.GrantService(
                new SqliteGrantStore(temp.resolve("core.db")),Clock.fixed(T.plusSeconds(20),ZoneOffset.UTC));
        assertEquals(new Quantity(0,0),core.balance("a"));
    }
    @Test void unauthorizedAndMismatchedFactsDoNotConfirmOrder() throws Exception {
        setup();
        order("o1");
        assertEquals("PAYMENT_FORBIDDEN",assertThrows(RechargeException.class,
                () -> payments(T.plusSeconds(20)).confirm("client","m",fact("p","o1",PRICE,10))).code());
        assertEquals(0,count("recharge_payment"));
        for (var money:java.util.List.of(new Money("USD",10000,2),new Money("CNY",10000,3),new Money("CNY",9999,2))) {
            var id=money.toString();
            var result=pay(id,fact(id,"o1",money,10),20);
            assertEquals(PaymentReceipt.Outcome.AMOUNT_MISMATCH,result.outcome());
            assertFalse(result.first());
        }
        assertEquals(3,count("recharge_payment"));
        assertEquals(RechargeOrder.Status.WAITING,service(T.plusSeconds(20)).order("user-app","o1").statusAt(T.plusSeconds(20)));
        assertTrue(pay("good",fact("good","o1",PRICE,10),21).first());
    }
    @Test void twoIdentitiesReplayAndConflictsPersistAcrossConnections() throws Exception {
        setup();
        order("o1");
        order("o2");
        var f=fact("p1","o1",PRICE,10);
        var original=pay("m1",f,20);
        assertEquals(original,pay("m1",f,30));
        assertEquals(original,pay("m2",f,30));
        for (var changed:java.util.List.of(fact("p1","o2",PRICE,10),fact("p1","o1",PRICE,11),
                fact("p1","o1",new Money("CNY",10001,2),10),fact("p2","o1",PRICE,10))) {
            assertEquals("IDEMPOTENCY_CONFLICT",assertThrows(RechargeException.class,
                    () -> pay("m2",changed,40)).code());
        }
        assertEquals("IDEMPOTENCY_CONFLICT",assertThrows(RechargeException.class,
                () -> pay("new",fact("p1","o2",PRICE,10),40)).code());
        assertEquals(1,count("recharge_payment"));
        assertEquals(2,count("recharge_payment_message"));
    }
    @Test void sourceScopesMessagesButNotAuthoritativePaymentIdentity() throws Exception {
        setup();
        order("o1");
        order("o2");
        var s=new RechargePaymentService(new SqliteRechargeRepository(db()),Clock.fixed(T.plusSeconds(20),ZoneOffset.UTC),
                source -> java.util.Set.of("trusted","other").contains(source));
        var first=fact("p1","o1",PRICE,10);
        var receipt=s.confirm("trusted","m1",first);
        assertEquals(receipt,s.confirm("other","m1",first));
        assertEquals("IDEMPOTENCY_CONFLICT",assertThrows(RechargeException.class,
                () -> s.confirm("other","m1",fact("p2","o2",PRICE,10))).code());
        assertEquals(PaymentReceipt.Outcome.ACCEPTED,s.confirm("other","m2",fact("p2","o2",PRICE,10)).outcome());
        assertEquals(2,count("recharge_payment"));
        assertEquals(3,count("recharge_payment_message"));
    }
    @Test void lateNotificationUsesOccurrenceAndPreservesCancellation() {
        setup();
        order("o1");
        order("o2");
        service(T.plusSeconds(30)).cancelOrder("user-app","o2");
        assertEquals(PaymentReceipt.Outcome.ACCEPTED,pay("m1",fact("p1","o1",PRICE,1799),2000).outcome());
        assertEquals(PaymentReceipt.Outcome.ACCEPTED,pay("m2",fact("p2","o2",PRICE,29),2000).outcome());
        var order=service(T.plusSeconds(2000)).order("user-app","o2");
        assertEquals(T.plusSeconds(30),order.cancelledAt());
        assertEquals(RechargeOrder.Status.PAID,order.statusAt(T.plusSeconds(2000)));
        assertEquals("ORDER_NOT_WAITING",assertThrows(RechargeException.class,
                () -> service(T.plusSeconds(2001)).cancelOrder("user-app","o2")).code());
    }
    @Test void outOfWindowUnknownAndSecondPaymentAreSeparateFacts() throws Exception {
        setup();
        order("o1");
        order("o2");
        service(T.plusSeconds(30)).cancelOrder("user-app","o2");
        assertEquals(PaymentReceipt.Outcome.OUTSIDE_WINDOW,pay("m1",fact("p1","o1",PRICE,1800),2000).outcome());
        assertEquals(PaymentReceipt.Outcome.OUTSIDE_WINDOW,pay("m2",fact("p2","o2",PRICE,30),2000).outcome());
        assertEquals(PaymentReceipt.Outcome.UNKNOWN_ORDER,pay("m3",fact("p3","missing",PRICE,10),2000).outcome());
        assertEquals(PaymentReceipt.Outcome.OUTSIDE_WINDOW,pay("m4",fact("p4","o1",PRICE,-1),2000).outcome());
        assertEquals(PaymentReceipt.Outcome.ACCEPTED,pay("m5",fact("p5","o1",PRICE,10),2000).outcome());
        var duplicate=pay("m6",fact("p6","o1",PRICE,11),2000);
        assertEquals(PaymentReceipt.Outcome.SECOND_PAYMENT,duplicate.outcome());
        assertFalse(duplicate.first());
        assertEquals(duplicate,pay("m7",duplicate.fact(),2001));
        assertEquals(6,count("recharge_payment"));
    }
    @Test void firstIsAcceptedOrderNotOccurrenceAndAcrossAccounts() {
        setup();
        accounts(T).open(new AccountLifecycle.Open("fixture","open-b","b",OWNER,0,new SourceRef("test","fixture","recharge")));
        order("o1");
        service(T).createOrder("user-app","o2","o2","p",OWNER,"b");
        assertTrue(pay("m1",fact("p1","o1",PRICE,20),30).first());
        assertFalse(pay("m2",fact("p2","o2",PRICE,10),40).first());
    }
    @Test void concurrentConfirmationsHaveExactlyOneMatchAndOneFirst() throws Exception {
        setup();
        order("o1");
        order("o2");
        var start=new CountDownLatch(1);
        try (var pool=Executors.newFixedThreadPool(3)) {
            var tasks=new java.util.ArrayList<Future<PaymentReceipt>>();
            for (int i=0;i<3;i++) {
                int n=i;
                tasks.add(pool.submit(() -> {
                    start.await();
                    return pay("m"+n,fact("p"+n,n==2?"o2":"o1",PRICE,10),20);
                }));
            }
            start.countDown();
            var results=new java.util.ArrayList<PaymentReceipt>();
            for (var task:tasks) {
                results.add(task.get(15,TimeUnit.SECONDS));
            }
            assertEquals(2,results.stream().filter(r -> r.outcome()==PaymentReceipt.Outcome.ACCEPTED).count());
            assertEquals(1,results.stream().filter(PaymentReceipt::first).count());
            assertEquals(1,results.stream().filter(r -> r.outcome()==PaymentReceipt.Outcome.SECOND_PAYMENT).count());
        }
        assertEquals(3,count("recharge_payment"));
    }
    @Test void messageFailureRollsBackPaymentAndFirst() throws Exception {
        setup();
        order("o1");
        sql("CREATE TRIGGER fail_message BEFORE INSERT ON recharge_payment_message BEGIN SELECT RAISE(ABORT,'test fault'); END");
        var fact=fact("p1","o1",PRICE,10);
        assertThrows(IllegalStateException.class,() -> pay("m1",fact,20));
        assertEquals(0,count("recharge_payment"));
        assertEquals(RechargeOrder.Status.WAITING,service(T.plusSeconds(20)).order("user-app","o1").statusAt(T.plusSeconds(20)));
        sql("DROP TRIGGER fail_message");
        assertTrue(pay("m1",fact,20).first());
    }
}
