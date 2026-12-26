package io.github.valuetodays.points.bootstrap;

import io.github.valuetodays.points.domain.Quantity;
import io.github.valuetodays.points.marketing.domain.BusinessEvent;
import io.github.valuetodays.points.marketing.domain.EventException;
import io.github.valuetodays.points.marketing.application.PersistentRewardFulfillment;
import io.github.valuetodays.points.marketing.infrastructure.SqliteRewardRepository;
import io.github.valuetodays.points.recharge.application.*;
import io.github.valuetodays.points.recharge.domain.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.valuetodays.points.bootstrap.RechargeMarketingIntegrationTest.*;

class RechargeRefundIntegrationTest {
    @TempDir Path temp;
    Fixture fixture() { return new Fixture(temp.resolve("refund")); }
    RechargeRefundService refunds(Fixture f,long at) {
        return new RechargeRefundService(f.recharge(),f.clock(at),"trusted"::equals,
                new SqliteRewardRepository(f.marketingDb,f.clock(at))::fenceFact);
    }
    RefundFact fact(String id,String payment,Money amount) {
        return new RefundFact(id,payment,amount,T.plusSeconds(25));
    }
    RefundReceipt refund(Fixture f,String message,RefundFact fact) {
        return refunds(f,40).confirm("trusted",message,fact);
    }

    @Test void exactRefundReplayAndConflict() {
        var f=fixture();
        f.paid();
        var original=fact("r1","p1",PRICE);
        assertEquals("REFUND_FORBIDDEN",assertThrows(RechargeException.class,
                ()->refunds(f,40).confirm("fake","rmsg",original)).code());
        var receipt=refund(f,"rmsg",original);
        assertEquals(RefundReceipt.Outcome.MATCHED,receipt.outcome());
        assertEquals(receipt,refunds(f,50).confirm("trusted","rmsg",original));
        assertEquals(receipt,refunds(f,50).confirm("trusted","alias",original));
        assertEquals("IDEMPOTENCY_CONFLICT",assertThrows(RechargeException.class,
                ()->refund(f,"alias",fact("r2","p1",PRICE))).code());
        assertEquals("IDEMPOTENCY_CONFLICT",assertThrows(RechargeException.class,
                ()->refund(f,"new",fact("r1","p2",PRICE))).code());
        assertEquals(RefundReceipt.Outcome.SECOND_REFUND,refund(f,"other",fact("r2","p1",PRICE)).outcome());
        assertEquals(new Quantity(0,0),f.core(50).balance("a"));
    }

    @Test void mismatchDoesNotFenceValidPayment() {
        var f=fixture();
        f.paid();
        assertEquals(RefundReceipt.Outcome.AMOUNT_MISMATCH,refund(f,"partial",fact("r1","p1",new Money("CNY",5000,2))).outcome());
        assertEquals(RefundReceipt.Outcome.AMOUNT_MISMATCH,refund(f,"currency",fact("r2","p1",new Money("USD",10000,2))).outcome());
        assertEquals(RefundReceipt.Outcome.AMOUNT_MISMATCH,refund(f,"scale",fact("r3","p1",new Money("CNY",10000,3))).outcome());
        assertEquals(RefundReceipt.Outcome.WAITING_PAYMENT,refund(f,"wrong",fact("r4","other",PRICE)).outcome());
        assertEquals(1000,f.purchases(41).fulfill("p1").request().items().getFirst().quantity().units());
    }

    @Test void refundBeforePaymentBlocksBothAndDoesNotRestoreFirst() {
        var f=fixture();
        f.setup();
        f.order("o1","a",OWNER);
        f.campaign(true,1000,3600);
        assertEquals(RefundReceipt.Outcome.WAITING_PAYMENT,refund(f,"rmsg",fact("r1","p1",PRICE)).outcome());
        assertTrue(f.pay("p1","m1","o1",10,50,PRICE).first());
        assertEquals(RefundReceipt.Outcome.MATCHED,refunds(f,51).refund("r1").outcome());
        assertEquals("PAYMENT_REFUNDED",assertThrows(RechargeException.class,()->f.purchases(51).fulfill("p1")).code());
        assertEquals("PAYMENT_REFUNDED",assertThrows(RechargeException.class,()->f.marketing("p1",51)).code());
        f.order("o2","a",OWNER);
        assertFalse(f.pay("p2","m2","o2",15,52,PRICE).first());
        assertEquals(new Quantity(0,0),f.core(52).balance("a"));
    }

    @Test void factFenceBlocksAllSelectedCampaignsAndNotOtherPayments() {
        var f=fixture();
        f.campaign("bonus",false,1000,3600);
        f.campaign("other",false,1000,3600);
        f.paid();
        assertEquals(2,f.marketing("p1",30).selections().size());
        refund(f,"rmsg",fact("r1","p1",PRICE));
        var repo=new SqliteRewardRepository(f.marketingDb,f.clock(41));
        var original=new BusinessEvent.FactIdentity("payments","p1");
        for (var campaign:java.util.List.of("bonus","other")) {
            assertEquals("REWARD_CORRECTED",assertThrows(EventException.class,
                    ()->repo.begin(original,campaign)).code());
        }
        f.order("o2","a",OWNER);
        f.pay("p2","m2","o2",11,42,PRICE);
        assertEquals(2,f.marketing("p2",43).selections().size());
        assertEquals(new Quantity(0,0),f.core(43).balance("a"));
    }

    @Test void alreadyValidatedEventCannotCreatePositivePlanAfterFence() {
        var f=fixture();
        f.campaign(true,1000,3600);
        f.paid();
        var schema=RechargeMarketingBridge.SCHEMA;
        var submission=new io.github.valuetodays.points.marketing.domain.EventSubmission(
                "recharge:v1:p1","payments","p1","payment.confirmed",1,T.plusSeconds(10),
                "o1","4:user1:u","a",java.util.Map.of("paid",10000L,"currency","CNY","scale",2L,"first",true));
        var validator=new io.github.valuetodays.points.marketing.application.BusinessEventValidator(
                RechargeMarketingBridge.authorization(f.recharge()),f.clock(30),java.util.List.of(schema));
        // Model the precise gap between successful authorization and actual intake.
        var validated=validator.validate(RechargeMarketingBridge.SOURCE,submission);
        refund(f,"rmsg",fact("r1","p1",PRICE));
        var repo=new SqliteRewardRepository(f.marketingDb,f.clock(41));
        var result=repo.receive(validated,schema,0);
        assertEquals(io.github.valuetodays.points.marketing.application.RewardIntakeResult.State.FAILED_FINAL,
                result.selections().getFirst().state());
        assertEquals("REWARD_CORRECTED",assertThrows(EventException.class,()->f.gift("p1",42,false)).code());
        assertEquals(new Quantity(0,0),f.core(42).balance("a"));
    }

    @Test void existingMarketingPlanAndPurchaseCannotStartAfterRefund() {
        var f=fixture();
        f.campaign(true,1000,3600);
        f.paid();
        f.marketing("p1",30);
        refund(f,"rmsg",fact("r1","p1",PRICE));
        assertEquals("PAYMENT_REFUNDED",assertThrows(RechargeException.class,()->f.purchases(41).fulfill("p1")).code());
        assertEquals("REWARD_CORRECTED",assertThrows(EventException.class,()->f.gift("p1",41,false)).code());
        assertEquals("REWARD_CORRECTED",assertThrows(EventException.class,()->f.gift("p1",41,true)).code());
        assertEquals(new Quantity(0,0),f.core(41).balance("a"));
    }

    @Test void claimedMarketingCanCommitLateButNoNewRecovery() {
        var f=fixture();
        f.campaign(true,1000,3600);
        f.paid();
        f.marketing("p1",30);
        var identity=new BusinessEvent.FactIdentity("payments","p1");
        var repo=new SqliteRewardRepository(f.marketingDb,f.clock(31));
        var work=repo.begin(identity,"bonus");
        var request=PersistentRewardFulfillment.requestFor(work.plan());
        refund(f,"rmsg",fact("r1","p1",PRICE));
        assertTrue(f.core(40).findGrant(request.caller(),request.requestId()).isEmpty());
        assertEquals("REWARD_CORRECTED",assertThrows(EventException.class,()->f.gift("p1",41,true)).code());
        var late=f.core(42).grant(request);
        repo.complete(identity,"bonus",late);
        repo.endAttempt(identity,"bonus",work.attemptId());
        assertEquals(late,f.gift("p1",43,true));
        assertEquals(new Quantity(200,0),f.core(43).balance("a"));
    }

    @Test void committedPurchaseReplayAndRefundRemainIndependent() {
        var f=fixture();
        f.paid();
        var grant=f.purchases(30).fulfill("p1");
        refund(f,"rmsg",fact("r1","p1",PRICE));
        assertEquals(grant,f.purchases(41).recover("p1"));
        assertEquals(new Quantity(1000,0),f.core(41).balance("a"));
    }

    @Test void simultaneousRefundAndGiftClaimConvergeWithoutAnyNewGrant() throws Exception {
        var f=fixture();
        f.campaign(true,1000,3600);
        f.paid();
        f.marketing("p1",30);
        var start=new CountDownLatch(1);
        var identity=new BusinessEvent.FactIdentity("payments","p1");
        try (var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->{start.await();return refund(f,"one",fact("r1","p1",PRICE));});
            var b=pool.submit(()->{
                start.await();
                try {
                    return new SqliteRewardRepository(f.marketingDb,f.clock(40)).begin(identity,"bonus");
                } catch (EventException ex) {
                    assertEquals("REWARD_CORRECTED",ex.code());
                    return null;
                }
            });
            start.countDown();
            assertEquals(RefundReceipt.Outcome.MATCHED,a.get(15,TimeUnit.SECONDS).outcome());
            var old=b.get(15,TimeUnit.SECONDS);
            assertEquals("REWARD_CORRECTED",assertThrows(EventException.class,()->f.gift("p1",41,true)).code());
            assertEquals(new Quantity(0,0),f.core(41).balance("a"));
            if (old!=null) {
                var request=PersistentRewardFulfillment.requestFor(old.plan());
                var grant=f.core(42).grant(request);
                var repo=new SqliteRewardRepository(f.marketingDb,f.clock(42));
                repo.complete(identity,"bonus",grant);
                repo.endAttempt(identity,"bonus",old.attemptId());
                assertEquals(grant,f.gift("p1",43,true));
            }
        }
    }

    @Test void earlyMismatchResolvesWithoutBlockingAndAnomalousPaymentStaysAnomaly() {
        var f=fixture();
        f.setup();
        f.order("o1","a",OWNER);
        assertEquals(RefundReceipt.Outcome.WAITING_PAYMENT,refund(f,"early",fact("r1","p1",new Money("CNY",5,2))).outcome());
        assertTrue(f.pay("p1","m1","o1",10,50,PRICE).first());
        assertEquals(RefundReceipt.Outcome.AMOUNT_MISMATCH,refunds(f,51).refund("r1").outcome());
        assertEquals(1000,f.purchases(52).fulfill("p1").request().items().getFirst().quantity().units());
        f.pay("p2","m2","missing",10,53,PRICE);
        assertEquals(RefundReceipt.Outcome.ORIGINAL_PAYMENT_NOT_ACCEPTED,refunds(f,54).confirm("trusted","bad",fact("r2","p2",PRICE)).outcome());
    }

    @Test void concurrentAliasesConverge() throws Exception {
        var f=fixture();
        f.paid();
        var start=new CountDownLatch(1);
        try (var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->{start.await();return refund(f,"one",fact("r1","p1",PRICE));});
            var b=pool.submit(()->{start.await();return refund(f,"two",fact("r1","p1",PRICE));});
            start.countDown();
            assertEquals(a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS));
        }
        assertEquals(RefundReceipt.Outcome.MATCHED,refunds(f,42).refund("r1").outcome());
    }
}
