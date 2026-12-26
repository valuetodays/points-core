package io.github.valuetodays.points.recharge.application;

import io.github.valuetodays.points.recharge.domain.*;
import io.github.valuetodays.points.recharge.infrastructure.SqliteRechargeRepository;
import io.github.valuetodays.points.application.AccountLifecycle;
import io.github.valuetodays.points.application.AccountService;
import io.github.valuetodays.points.application.GrantService;
import io.github.valuetodays.points.application.GrantRequest;
import io.github.valuetodays.points.application.GrantItem;
import io.github.valuetodays.points.application.GrantReceipt;
import io.github.valuetodays.points.domain.*;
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

class PersistentPurchaseTest {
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
    private GrantService core(long seconds) {
        return new GrantService(new SqliteGrantStore(temp.resolve("core.db")),Clock.fixed(T.plusSeconds(seconds),ZoneOffset.UTC));
    }
    private RechargePurchaseService purchases(long seconds) {
        return new RechargePurchaseService(new SqliteRechargeRepository(db()),core(seconds));
    }
    private void paid() {
        setup();
        order("o1");
        pay("m1",fact("payment1","o1",PRICE,10),20);
    }
    private void transition(AccountAction action,long revision) {
        accounts(T.plusSeconds(21+revision)).transition(new AccountLifecycle.Transition("fixture",
                "transition"+revision,"a",action,revision,new SourceRef("test","fixture","recharge"),"fixture"));
    }
    @Test void refundRacingClaimedPurchaseNeverTreatsEmptyLookupAsUngrant() throws Exception {
        paid();
        var claimed=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        try (var pool=Executors.newFixedThreadPool(1)) {
            var old=pool.submit(()->{
                var work=purchases(21).begin("payment1");
                claimed.countDown();
                if (!release.await(10,TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Test latch timeout");
                }
                return core(42).grant(work.request());
            });
            try {
                assertTrue(claimed.await(10,TimeUnit.SECONDS));
                var marketing=new io.github.valuetodays.points.marketing.infrastructure.SqliteRewardRepository(
                        temp.resolve("marketing.db"),Clock.fixed(T.plusSeconds(40),ZoneOffset.UTC));
                var refunds=new RechargeRefundService(new SqliteRechargeRepository(db()),
                        Clock.fixed(T.plusSeconds(40),ZoneOffset.UTC),"trusted"::equals,marketing::fenceFact);
                var refund=new RefundFact("r1","payment1",PRICE,T.plusSeconds(25));
                assertEquals(RefundReceipt.Outcome.MATCHED,refunds.confirm("trusted","m",refund).outcome());
                var work=purchases(41).purchase("payment1");
                assertEquals(PurchaseWork.State.UNKNOWN,work.state());
                assertTrue(core(41).findGrant(work.request().caller(),work.request().requestId()).isEmpty());
                assertEquals("PAYMENT_REFUNDED",assertThrows(RechargeException.class,
                        ()->purchases(41).recover("payment1")).code());
                assertEquals(PurchaseWork.State.UNKNOWN,purchases(41).purchase("payment1").state());
            } finally {
                release.countDown();
            }
            var receipt=old.get(15,TimeUnit.SECONDS);
            assertEquals(receipt,purchases(43).recover("payment1"));
            assertEquals(PurchaseWork.State.SUCCEEDED,purchases(43).purchase("payment1").state());
            assertEquals(POINTS,core(43).balance("a"));
        }
    }

    private void acceptMatchedRefund() {
        var marketing=new io.github.valuetodays.points.marketing.infrastructure.SqliteRewardRepository(
                temp.resolve("marketing.db"),Clock.fixed(T.plusSeconds(40),ZoneOffset.UTC));
        var service=new RechargeRefundService(new SqliteRechargeRepository(db()),
                Clock.fixed(T.plusSeconds(40),ZoneOffset.UTC),"trusted"::equals,marketing::fenceFact);
        assertEquals(RefundReceipt.Outcome.MATCHED,service.confirm("trusted","refund-msg",
                new RefundFact("r1","payment1",PRICE,T.plusSeconds(25))).outcome());
    }

    private RechargePurchaseReversal reversal(long at) {
        return new RechargePurchaseReversal(new SqliteRechargeRepository(db()),core(at));
    }

    @Test void oldActivePurchaseMayCommitAfterRefundAndThenBeRevoked() throws Exception {
        paid();
        var claimed=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        try (var pool=Executors.newFixedThreadPool(1)) {
            var old=pool.submit(()->{
                var work=purchases(21).begin("payment1");
                claimed.countDown();
                if (!release.await(10,TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Timeout");
                }
                return core(42).grant(work.request());
            });
            try {
                assertTrue(claimed.await(10,TimeUnit.SECONDS));
                acceptMatchedRefund();
                var waiting=reversal(41).reverse("r1");
                assertEquals(PurchaseReversal.State.WAIT_EXECUTION,waiting.state());
                assertEquals(waiting,reversal(41).result("r1").orElseThrow());
                assertEquals(POINTS,waiting.remainingResponsibility());
                assertEquals(new Quantity(0,0),core(41).balance("a"));
            } finally {
                release.countDown();
            }
            var grant=old.get(15,TimeUnit.SECONDS);
            var result=reversal(43).reverse("r1");
            assertEquals(PurchaseReversal.State.REVOKED,result.state());
            assertEquals(grant.id(),purchases(43).purchase("payment1").grantId());
            assertEquals(new Quantity(0,0),result.remainingResponsibility());
            assertEquals(new Quantity(0,0),core(43).balance("a"));
        }
    }

    @Test void legacyUnknownCannotBeProvenUngrantByEmptyCore() throws Exception {
        paid();
        var work=purchases(21).begin("payment1");
        // Simulate persisted RCH-05A UNKNOWN upgraded from a version with no proof tables.
        sql("DROP TABLE recharge_purchase_attempt");
        sql("DROP TABLE recharge_purchase_tracking");
        acceptMatchedRefund();
        assertTrue(core(41).findGrant(work.request().caller(),work.request().requestId()).isEmpty());
        assertEquals(PurchaseReversal.State.WAIT_EXECUTION,reversal(41).reverse("r1").state());
        assertEquals(PurchaseReversal.State.WAIT_EXECUTION,reversal(42).reverse("r1").state());
        assertEquals(POINTS,reversal(42).result("r1").orElseThrow().remainingResponsibility());
        assertEquals(new Quantity(0,0),core(42).balance("a"));
    }

    @Test void concurrentFullReversalUsesOneStableCoreReceipt() throws Exception {
        paid();
        purchases(21).fulfill("payment1");
        acceptMatchedRefund();
        var start=new CountDownLatch(1);
        try (var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->{start.await();return reversal(41).reverse("r1");});
            var b=pool.submit(()->{start.await();return reversal(41).reverse("r1");});
            start.countDown();
            var one=a.get(15,TimeUnit.SECONDS);
            assertEquals(PurchaseReversal.State.REVOKED,one.state());
            assertEquals(one,b.get(15,TimeUnit.SECONDS));
            assertEquals(one,reversal(42).result("r1").orElseThrow());
        }
        assertEquals(new Quantity(0,0),core(42).balance("a"));
    }

    @Test void originalPlanFrozenAtPaymentAndActualPermanentBatch() {
        paid();
        var plan=purchases(20).purchase("payment1");
        assertEquals(PurchaseWork.State.PENDING,plan.state());
        assertEquals("a",plan.request().accountId());
        assertEquals(POINTS,plan.request().items().getFirst().quantity());
        service(T.plusSeconds(21)).revisePackage("ops","rev","p",new Money("CNY",20000,2),new Quantity(9000,0));
        assertEquals(new Quantity(0,0),core(21).balance("a"));
        var receipt=purchases(22).fulfill("payment1");
        assertEquals(plan.request(),receipt.request());
        assertEquals(1,receipt.batches().size());
        assertEquals("purchased",receipt.batches().getFirst().nature());
        assertEquals(new SourceRef("recharge","purchase","payment1"),receipt.batches().getFirst().source());
        assertEquals(ValidityIntent.IMMEDIATE_PERMANENT,receipt.windows().getFirst().intent());
        assertEquals(UsageScope.ANY,receipt.scopes().getFirst());
        assertEquals(POINTS,core(100000).balance("a"));
        var result=purchases(100000).purchase("payment1");
        assertEquals(PurchaseWork.State.SUCCEEDED,result.state());
        assertEquals(receipt.id(),result.grantId());
        assertEquals(receipt.batches().getFirst().id(),result.batchId());
    }
    @Test void repeatAndParallelCallsReturnOriginalReceipt() throws Exception {
        paid();
        var first=purchases(22).fulfill("payment1");
        pay("m2",fact("payment1","o1",PRICE,10),30);
        var start=new CountDownLatch(1);
        try (var pool=Executors.newFixedThreadPool(4)) {
            var tasks=new java.util.ArrayList<Future<GrantReceipt>>();
            for(int i=0;i<4;i++) {
                tasks.add(pool.submit(()->{start.await();return purchases(40).fulfill("payment1");}));
            }
            start.countDown();
            for(var task:tasks) {
                assertEquals(first,task.get(15,TimeUnit.SECONDS));
            }
        }
        assertEquals(POINTS,core(40).balance("a"));
        assertEquals(1,count("recharge_purchase"));
    }
    @Test void concurrentInitialFulfillmentConverges() throws Exception {
        paid();
        var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(4)) {
            var tasks=new java.util.ArrayList<Future<GrantReceipt>>();
            for(int i=0;i<4;i++) {
                tasks.add(pool.submit(()->{start.await();return purchases(22).fulfill("payment1");}));
            }
            start.countDown();
            var result=tasks.getFirst().get(15,TimeUnit.SECONDS);
            for(var task:tasks) {
                assertEquals(result,task.get(15,TimeUnit.SECONDS));
            }
        }
        assertEquals(POINTS,core(40).balance("a"));
        assertEquals(PurchaseWork.State.SUCCEEDED,purchases(40).purchase("payment1").state());
    }
    @Test void stoppedBeforeCommitResumesSameRequest() {
        paid();
        var started=purchases(21).begin("payment1");
        assertEquals(PurchaseWork.State.UNKNOWN,started.state());
        assertTrue(core(22).findGrant(started.request().caller(),started.request().requestId()).isEmpty());
        var receipt=purchases(23).recover("payment1");
        assertEquals(started.request(),receipt.request());
        assertEquals(POINTS,core(23).balance("a"));
    }
    @Test void coreCommitWithFailedCompletionRecoversOriginalReceipt() throws Exception {
        paid();
        sql("CREATE TRIGGER fail_purchase BEFORE UPDATE ON recharge_purchase WHEN NEW.state='SUCCEEDED' BEGIN SELECT RAISE(ABORT,'test fault'); END");
        assertThrows(IllegalStateException.class,()->purchases(22).fulfill("payment1"));
        var unknown=purchases(23).purchase("payment1");
        assertEquals(PurchaseWork.State.UNKNOWN,unknown.state());
        var original=core(23).findGrant(unknown.request().caller(),unknown.request().requestId()).orElseThrow();
        assertEquals(POINTS,core(23).balance("a"));
        sql("DROP TRIGGER fail_purchase");
        assertEquals(original,purchases(24).recover("payment1"));
        assertEquals(POINTS,core(24).balance("a"));
        assertEquals(PurchaseWork.State.SUCCEEDED,purchases(24).purchase("payment1").state());
    }
    @Test void restrictedAccountPreservesPaidAndRecoversAfterRestore() {
        paid();
        transition(AccountAction.RESTRICT,0);
        assertThrows(DomainException.class,()->purchases(22).fulfill("payment1"));
        assertEquals(PurchaseWork.State.UNKNOWN,purchases(22).purchase("payment1").state());
        assertEquals(RechargeOrder.Status.PAID,service(T.plusSeconds(22)).order("user-app","o1").statusAt(T.plusSeconds(22)));
        assertEquals(new Quantity(0,0),core(22).balance("a"));
        transition(AccountAction.RESTORE,1);
        assertEquals(POINTS,purchases(24).recover("payment1").batches().getFirst().originalQuantity());
    }
    @Test void closedAccountRemainsPaidButNotFulfilled() {
        paid();
        transition(AccountAction.RESTRICT,0);
        transition(AccountAction.CLOSE,1);
        assertThrows(DomainException.class,()->purchases(24).fulfill("payment1"));
        assertEquals(PurchaseWork.State.UNKNOWN,purchases(24).purchase("payment1").state());
        assertEquals(RechargeOrder.Status.PAID,service(T.plusSeconds(24)).order("user-app","o1").statusAt(T.plusSeconds(24)));
        assertEquals(new Quantity(0,0),core(24).balance("a"));
    }
    @Test void noPlanForAnomalyOrUnknownPayment() throws Exception {
        setup();
        order("o1");
        pay("m1",fact("bad","o1",new Money("CNY",9999,2),10),20);
        assertEquals("PURCHASE_NOT_FOUND",assertThrows(RechargeException.class,()->purchases(22).fulfill("bad")).code());
        assertEquals("PURCHASE_NOT_FOUND",assertThrows(RechargeException.class,()->purchases(22).recover("missing")).code());
        assertEquals(0,count("recharge_purchase"));
        assertEquals(new Quantity(0,0),core(22).balance("a"));
    }
    @Test void purchasePlanAndPaymentCommitAtomically() throws Exception {
        setup();
        order("o1");
        sql("CREATE TRIGGER fail_plan BEFORE INSERT ON recharge_purchase BEGIN SELECT RAISE(ABORT,'test fault'); END");
        assertThrows(IllegalStateException.class,()->pay("m1",fact("payment1","o1",PRICE,10),20));
        assertEquals(0,count("recharge_payment"));
        assertEquals(0,count("recharge_purchase"));
        sql("DROP TRIGGER fail_plan");
        assertTrue(pay("m1",fact("payment1","o1",PRICE,10),21).first());
        assertEquals(PurchaseWork.State.PENDING,purchases(21).purchase("payment1").state());
    }
    @Test void upgradeFromRch02AcceptedFactsUsesOriginalOrderSnapshot() throws Exception {
        paid();
        var original=purchases(20).purchase("payment1").request();
        service(T.plusSeconds(21)).revisePackage("ops","rev","p",new Money("CNY",20000,2),new Quantity(5000,0));
        sql("DROP TABLE recharge_purchase");
        assertEquals(original,purchases(22).purchase("payment1").request());
        assertEquals(PurchaseWork.State.PENDING,purchases(22).purchase("payment1").state());
        assertEquals(original,purchases(23).fulfill("payment1").request());
    }
    @Test void confirmedReceiptLinkMismatchIsNotSilentlyRepaired() throws Exception {
        paid();
        purchases(22).fulfill("payment1");
        sql("UPDATE recharge_purchase SET batch_id='wrong' WHERE payment_id='payment1'");
        assertEquals("PURCHASE_RECEIPT_MISMATCH",assertThrows(RechargeException.class,
                ()->purchases(23).recover("payment1")).code());
        assertEquals(POINTS,core(23).balance("a"));
    }
    @Test void conflictingCoreRequestNeverCompletesOrChangesIdentity() {
        paid();
        var plan=purchases(21).purchase("payment1");
        var request=plan.request();
        core(21).grant(new GrantRequest(request.caller(),request.requestId(),request.accountId(),
                java.util.List.of(new GrantItem("other",new SourceRef("test","conflict","x"),new Quantity(1,0)))));
        assertEquals("PURCHASE_RECEIPT_MISMATCH",assertThrows(RechargeException.class,()->purchases(22).recover("payment1")).code());
        assertEquals(PurchaseWork.State.UNKNOWN,purchases(22).purchase("payment1").state());
        assertEquals(new Quantity(1,0),core(22).balance("a"));
    }
}
