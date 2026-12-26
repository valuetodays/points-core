package io.github.valuetodays.points.bootstrap;

import io.github.valuetodays.points.application.*;
import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.infrastructure.SqliteGrantStore;
import io.github.valuetodays.points.marketing.application.*;
import io.github.valuetodays.points.marketing.domain.*;
import io.github.valuetodays.points.marketing.infrastructure.*;
import io.github.valuetodays.points.recharge.application.*;
import io.github.valuetodays.points.recharge.domain.*;
import io.github.valuetodays.points.recharge.infrastructure.SqliteRechargeRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class RechargeMarketingIntegrationTest {
    @TempDir Path temp;
    static final Instant T=Instant.EPOCH;
    static final OwnerRef OWNER=new OwnerRef("user","u");
    static final Money PRICE=new Money("CNY",10000,2);
    static final class Fixture {
        final Path rechargeDb,marketingDb,coreDb;
        Fixture(Path base) {
            rechargeDb=base.resolveSibling(base.getFileName()+"-recharge.db");
            marketingDb=base.resolveSibling(base.getFileName()+"-marketing.db");
            coreDb=base.resolveSibling(base.getFileName()+"-core.db");
        }
        Clock clock(long at) { return Clock.fixed(T.plusSeconds(at),ZoneOffset.UTC); }
        SqliteRechargeRepository recharge() { return new SqliteRechargeRepository(rechargeDb); }
        AccountService accounts(long at) { return new AccountService(new SqliteGrantStore(coreDb),clock(at)); }
        GrantService core(long at) { return new GrantService(new SqliteGrantStore(coreDb),clock(at)); }
        RechargeService orders(long at) {
            return new RechargeService(recharge(),"CNY",2,Duration.ofMinutes(30),clock(at),accounts(at),
                    new RechargeAuthorization() {
                        public boolean managePackage(String caller,String id) { return "ops".equals(caller); }
                        public boolean order(String caller,String id,OwnerRef owner,String account,OrderAction action) {
                            return "app".equals(caller);
                        }
                    });
        }
        void open(String account,OwnerRef owner) {
            accounts(0).open(new AccountLifecycle.Open("fixture","open:"+account,account,owner,0,
                    new SourceRef("test","fixture",account)));
        }
        void setup() {
            open("a",OWNER);
            orders(0).createPackage("ops","package","p",PRICE,new Quantity(1000,0));
        }
        void order(String id,String account,OwnerRef owner) {
            orders(0).createOrder("app",id,id,"p",owner,account);
        }
        PaymentReceipt pay(String id,String message,String order,long occurred,long received,Money amount) {
            return new RechargePaymentService(recharge(),clock(received),"trusted"::equals).confirm("trusted",message,
                    new PaymentFact(id,order,amount,T.plusSeconds(occurred)));
        }
        void paid() {
            setup();
            order("o1","a",OWNER);
            pay("p1","m1","o1",10,20,PRICE);
        }
        void campaign(boolean firstOnly,long budget,long end) {
            campaign("bonus",firstOnly,budget,end);
        }
        void campaign(String id,boolean firstOnly,long budget,long end) {
            var schema=RechargeMarketingBridge.SCHEMA;
            var binding=RechargeMarketingBridge.BINDING;
            var admin=new PersistentCampaignAdministration(new SqliteCampaignRepository(marketingDb),(s,i,a)->"ops".equals(s),
                    clock(0),Set.of(schema.eventType()),List.of(schema),List.of(binding));
            var settings=new RewardSettings("gift",new SourceRef("marketing","campaign",id),UsageScope.ANY,
                    null,Duration.ofDays(30),null,0);
            var config=new CampaignConfig(schema.eventType(),null,0,T,T.plusSeconds(end),firstOnly?schema:null,
                    firstOnly?new Condition.Comparison("first",Condition.Operator.EQ,List.of(true)):null,List.of(),
                    new RewardPolicy.Proportional("CNY",2,0,2,1,0,null),binding,settings,budget);
            admin.createDraft(id,config,"ops","draft");
            admin.publish(id,1,"ops","publish");
        }
        PersistentRewardIntake intake(long at,boolean allowed) {
            var repo=recharge();
            var policy=RechargeMarketingBridge.authorization(repo);
            return new PersistentRewardIntake(new BusinessEventValidator((s,e)->allowed && policy.allowed(s,e),
                    clock(at),List.of(RechargeMarketingBridge.SCHEMA)),new SqliteRewardRepository(marketingDb,clock(at)));
        }
        RewardIntakeResult marketing(String id,long at,boolean allowed) {
            return new RechargeMarketingBridge(recharge(),intake(at,allowed)).receive(id);
        }
        RewardIntakeResult marketing(String id,long at) { return marketing(id,at,true); }
        RechargePurchaseService purchases(long at) { return new RechargePurchaseService(recharge(),core(at)); }
        GrantReceipt gift(String id,long at,boolean recover) {
            var service=new PersistentRewardFulfillment(new SqliteRewardRepository(marketingDb,clock(at)),core(at));
            var fact=new BusinessEvent.FactIdentity(RechargeMarketingBridge.SCHEMA.factDomain(),id);
            return recover?service.recover(fact,"bonus"):service.fulfill(fact,"bonus");
        }
        void transition(AccountAction action,long revision,long at) {
            accounts(at).transition(new AccountLifecycle.Transition("fixture","t"+revision,"a",action,revision,
                    new SourceRef("test","fixture","a"),"scenario"));
        }
    }
    Fixture fixture() { return new Fixture(temp.resolve("case")); }

    @Test void truePaymentFactGrantsIndependentGiftBeforePurchase() {
        var f=fixture();
        f.campaign(true,1000,3600);
        f.paid();
        var intake=f.marketing("p1",30);
        var event=intake.qualification().receipt().event();
        assertEquals(T.plusSeconds(10),event.occurredAt());
        assertEquals(T.plusSeconds(30),intake.qualification().receipt().receivedAt());
        assertEquals(Map.of("paid",10000L,"currency","CNY","scale",2L,"first",true),event.attributes());
        assertEquals("a",event.accountId());
        assertEquals("o1",event.subjectId());
        assertEquals(PurchaseWork.State.PENDING,f.purchases(30).purchase("p1").state());
        assertEquals(new Quantity(200,0),intake.selections().getFirst().plan().item().quantity());
        var gift=f.gift("p1",31,false);
        assertEquals(new Quantity(200,0),f.core(31).balance("a"));
        var purchase=f.purchases(32).fulfill("p1");
        assertEquals(new Quantity(1200,0),f.core(32).balance("a"));
        assertEquals(2,f.core(32).assets("a").size());
        assertNotEquals(purchase.id(),gift.id());
        assertNotEquals(purchase.request().caller(),gift.request().caller());
        assertNotEquals(purchase.batches().getFirst().id(),gift.batches().getFirst().id());
        assertEquals("purchased",purchase.batches().getFirst().nature());
        assertEquals("gift",gift.batches().getFirst().nature());
        assertEquals("recharge",purchase.batches().getFirst().source().domain());
        assertEquals("marketing",gift.batches().getFirst().source().domain());
        assertEquals(T.plusSeconds(10).plus(Duration.ofDays(30)),gift.windows().getFirst().intent().expiresAt());
    }
    @Test void noCampaignOrNoEligibilityDoesNotBlockPurchase() {
        var f=fixture();
        f.paid();
        assertTrue(f.marketing("p1",30).selections().isEmpty());
        // No retroactive calculation after publishing.
        f.campaign(true,1000,3600);
        assertTrue(f.marketing("p1",31).selections().isEmpty());
        assertEquals(1000,f.purchases(32).fulfill("p1").batches().getFirst().originalQuantity().units());
        f.order("o2","a",OWNER);
        f.pay("p2","m2","o2",11,33,PRICE);
        assertTrue(f.marketing("p2",34).selections().isEmpty());
        f.purchases(35).fulfill("p2");
        assertEquals(new Quantity(2000,0),f.core(35).balance("a"));
    }
    @Test void insufficientMarketingBudgetDoesNotBlockPurchase() {
        var f=fixture();
        f.campaign(false,100,3600);
        f.paid();
        var selected=f.marketing("p1",30).selections().getFirst();
        assertEquals(RewardIntakeResult.State.BUDGET_INSUFFICIENT,selected.state());
        f.purchases(31).fulfill("p1");
        assertEquals(new Quantity(1000,0),f.core(32).balance("a"));
    }
    @Test void paymentReplayAndMarketingReplayKeepOriginalPlanAndReceipt() {
        var f=fixture();
        f.campaign(true,1000,3600);
        f.paid();
        var first=f.marketing("p1",30);
        var gift=f.gift("p1",31,false);
        f.pay("p1","other-message","o1",10,32,PRICE);
        var replay=f.marketing("p1",4000);
        assertEquals(EventReceiptResult.Disposition.MESSAGE_REPLAY,replay.qualification().disposition());
        assertEquals(first.qualification().receipt(),replay.qualification().receipt());
        assertEquals(first.selections().getFirst().plan(),replay.selections().getFirst().plan());
        assertEquals(gift,f.gift("p1",4001,true));
        assertEquals(new Quantity(200,0),f.core(4001).balance("a"));
    }
    @Test void lateFirstReceiptDoesNotExtendCampaignWindow() {
        var f=fixture();
        f.campaign(true,1000,100);
        f.paid();
        var late=f.marketing("p1",100);
        assertTrue(late.selections().isEmpty());
        assertEquals(QualificationDecision.Outcome.RECEIPT_NOT_ACTIVE,late.qualification().decisions().getFirst().outcome());
        f.purchases(101).fulfill("p1");
        assertEquals(new Quantity(1000,0),f.core(101).balance("a"));
    }
    @Test void firstIsPerOwnerAcrossAccountsAndNotByActualOccurrenceOrdering() throws Exception {
        var f=fixture();
        f.campaign(true,1000,3600);
        f.setup();
        f.open("b",OWNER);
        f.open("c",new OwnerRef("org","u"));
        f.order("o1","a",OWNER);
        f.order("o2","b",OWNER);
        f.order("o3","c",new OwnerRef("org","u"));
        var start=new CountDownLatch(1);
        PaymentReceipt a,b;
        try (var pool=Executors.newFixedThreadPool(2)) {
            var one=pool.submit(()->{start.await();return f.pay("p1","m1","o1",20,30,PRICE);});
            var two=pool.submit(()->{start.await();return f.pay("p2","m2","o2",10,30,PRICE);});
            start.countDown();
            a=one.get(15,TimeUnit.SECONDS);
            b=two.get(15,TimeUnit.SECONDS);
        }
        assertNotEquals(a.first(),b.first());
        assertTrue(f.pay("p3","m3","o3",10,31,PRICE).first());
        var x=f.marketing("p1",32);
        var y=f.marketing("p2",32);
        var z=f.marketing("p3",32);
        assertEquals(x.qualification().receipt().event().beneficiaryId(),y.qualification().receipt().event().beneficiaryId());
        assertNotEquals(x.qualification().receipt().event().beneficiaryId(),z.qualification().receipt().event().beneficiaryId());
        assertEquals(a.first()?1:0,x.selections().size());
        assertEquals(b.first()?1:0,y.selections().size());
        assertEquals(1,z.selections().size());
    }
    @Test void marketingFailureAndPurchaseUnknownRecoverIndependently() {
        var f=fixture();
        f.campaign(true,1000,3600);
        f.paid();
        assertEquals("UNTRUSTED_EVENT",assertThrows(EventException.class,()->f.marketing("p1",30,false)).code());
        f.transition(AccountAction.RESTRICT,0,31);
        assertThrows(DomainException.class,()->f.purchases(32).fulfill("p1"));
        var intake=f.marketing("p1",33);
        assertEquals(1,intake.selections().size());
        assertEquals(PurchaseWork.State.UNKNOWN,f.purchases(33).purchase("p1").state());
        assertThrows(DomainException.class,()->f.gift("p1",34,false));
        f.transition(AccountAction.RESTORE,1,35);
        var replay=f.marketing("p1",36);
        assertEquals(intake.selections().getFirst().plan(),replay.selections().getFirst().plan());
        f.gift("p1",37,true);
        f.purchases(38).recover("p1");
        assertEquals(new Quantity(1200,0),f.core(38).balance("a"));
    }
    @Test void failedMarketingWriteCanRetryWithoutBlockingPurchase() throws Exception {
        var f=fixture();
        f.campaign(true,1000,3600);
        f.paid();
        f.intake(30,true);
        try (var c=java.sql.DriverManager.getConnection("jdbc:sqlite:"+f.marketingDb);
             var st=c.createStatement()) {
            st.executeUpdate("CREATE TRIGGER fail_selection BEFORE INSERT ON marketing_reward_selection BEGIN SELECT RAISE(ABORT,'test fault'); END");
        }
        assertThrows(RuntimeException.class,()->f.marketing("p1",30));
        f.purchases(31).fulfill("p1");
        assertEquals(new Quantity(1000,0),f.core(31).balance("a"));
        try (var c=java.sql.DriverManager.getConnection("jdbc:sqlite:"+f.marketingDb);
             var st=c.createStatement()) {
            st.executeUpdate("DROP TRIGGER fail_selection");
        }
        var recovered=f.marketing("p1",32);
        assertEquals(EventReceiptResult.Disposition.RECEIVED,recovered.qualification().disposition());
        assertEquals(T.plusSeconds(32),recovered.qualification().receipt().receivedAt());
        f.gift("p1",33,false);
        assertEquals(new Quantity(1200,0),f.core(33).balance("a"));
    }
    @Test void anomalyAndForgedPayloadCannotReceiveMarketing() {
        var f=fixture();
        f.campaign(true,1000,3600);
        f.paid();
        f.pay("bad","bad-msg","o1",10,21,new Money("CNY",9999,2));
        assertEquals("PAYMENT_NOT_ACCEPTED",assertThrows(RechargeException.class,()->f.marketing("bad",30)).code());
        assertEquals("PAYMENT_NOT_FOUND",assertThrows(RechargeException.class,()->f.marketing("missing",30)).code());
        var event=f.marketing("p1",30).qualification().receipt().event();
        var forged=new EventSubmission(event.message().eventId(),event.fact().domain(),event.fact().factId(),
                event.eventType(),event.schemaVersion(),event.occurredAt(),event.subjectId(),event.beneficiaryId(),
                event.accountId(),Map.of("paid",999999L,"currency","CNY","scale",2L,"first",true));
        assertEquals("UNTRUSTED_EVENT",assertThrows(EventException.class,
                ()->f.intake(31,true).receive(RechargeMarketingBridge.SOURCE,forged,0)).code());
        assertEquals(new Quantity(0,0),f.core(31).balance("a"));
    }
    @Test void lateEarlierPaymentNeverReordersFirst() {
        var f=fixture();
        f.campaign(true,1000,3600);
        f.paid();
        f.order("o2","a",OWNER);
        assertFalse(f.pay("p2","m2","o2",5,31,PRICE).first());
        assertTrue(f.marketing("p2",32).selections().isEmpty());
        assertEquals(1,f.marketing("p1",33).selections().size());
    }
}
