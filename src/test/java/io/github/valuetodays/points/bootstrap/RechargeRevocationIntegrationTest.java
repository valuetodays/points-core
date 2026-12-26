package io.github.valuetodays.points.bootstrap;

import io.github.valuetodays.points.application.*;
import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.marketing.domain.BusinessEvent;
import io.github.valuetodays.points.marketing.infrastructure.SqliteRewardRepository;
import io.github.valuetodays.points.marketing.application.PersistentRewardFulfillment;
import io.github.valuetodays.points.recharge.application.*;
import io.github.valuetodays.points.recharge.domain.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.valuetodays.points.bootstrap.RechargeMarketingIntegrationTest.*;

class RechargeRevocationIntegrationTest {
    @TempDir Path temp;
    Fixture fixture() { return new Fixture(temp.resolve("revoke")); }
    static RechargePurchaseReversal purchases(Fixture f,long at) {
        return new RechargePurchaseReversal(f.recharge(),f.core(at));
    }
    static RechargeMarketingReversal marketing(Fixture f,long at) {
        return new RechargeMarketingReversal(f.recharge(),new SqliteRewardRepository(f.marketingDb,f.clock(at)),f.core(at),f.clock(at));
    }
    static void refund(Fixture f) {
        new RechargeRefundService(f.recharge(),f.clock(40),"trusted"::equals,
                new SqliteRewardRepository(f.marketingDb,f.clock(40))::fenceFact)
                .confirm("trusted","m",new RefundFact("r1","p1",PRICE,T.plusSeconds(35)));
    }
    static void both(Fixture f) {
        f.campaign(false,1000,3600);
        f.paid();
        f.purchases(21).fulfill("p1");
        f.marketing("p1",22);
        f.gift("p1",23,false);
    }
    static void consume(Fixture f,long units,long at) {
        f.core(at).consume(new ConsumptionRequest("usage","consume:"+at,"a",new Quantity(units,0),"video",
                new SourceRef("usage","test","consume:"+at)));
    }

    @Test void successfulIndependentFullReversalAndReplay() {
        var f=fixture();
        both(f);
        refund(f);
        var p=purchases(f,41).reverse("r1");
        assertEquals(PurchaseReversal.State.REVOKED,p.state());
        assertEquals(new Quantity(200,0),f.core(41).balance("a"));
        var gifts=marketing(f,42).reverse("r1");
        assertEquals(1,gifts.size());
        assertEquals("REVOKED",gifts.getFirst().state().name());
        assertEquals(new Quantity(0,0),f.core(42).balance("a"));
        assertEquals(p,purchases(f,43).reverse("r1"));
        assertEquals(gifts,marketing(f,44).reverse("r1"));
        assertEquals(p,purchases(f,45).result("r1").orElseThrow());
        assertEquals(2,f.core(45).assets("a").size());
        var summary=new SqliteRewardRepository(f.marketingDb,f.clock(45)).campaignRewardSummary("bonus");
        assertEquals(200,summary.occupiedUnits());
        assertEquals(200,summary.succeededUnits());
    }

    @Test void consumedGiftDoesNotTakePurchasedOrLaterPoints() {
        var f=fixture();
        both(f);
        consume(f,50,30);
        refund(f);
        assertEquals(PurchaseReversal.State.REVOKED,purchases(f,41).reverse("r1").state());
        f.order("o2","a",OWNER);
        f.pay("p2","m2","o2",10,42,PRICE);
        f.purchases(43).fulfill("p2");
        var result=marketing(f,44).reverse("r1").getFirst();
        assertEquals("WAIT_COORDINATION",result.state().name());
        assertEquals(200,result.revocation().requested().units());
        assertEquals(50,result.revocation().shortfall().current().consumed().units());
        assertEquals(150,result.revocation().shortfall().current().remaining().units());
        assertEquals(new Quantity(1150,0),f.core(44).balance("a"));
        assertEquals(result,marketing(f,45).reverse("r1").getFirst());
    }

    @Test void consumedPurchaseDoesNotTouchLaterPurchase() {
        var f=fixture();
        f.paid();
        f.purchases(21).fulfill("p1");
        consume(f,100,30);
        refund(f);
        f.order("o2","a",OWNER);
        f.pay("p2","m2","o2",10,42,PRICE);
        f.purchases(43).fulfill("p2");
        var result=purchases(f,44).reverse("r1");
        assertEquals(PurchaseReversal.State.WAIT_COORDINATION,result.state());
        assertEquals(1000,result.requested().units());
        assertEquals(100,result.shortfall().current().consumed().units());
        assertEquals(900,result.shortfall().current().remaining().units());
        assertEquals(new Quantity(1900,0),f.core(44).balance("a"));
        assertEquals(result,purchases(f,45).result("r1").orElseThrow());
    }

    @Test void frozenPurchaseDoesNotAutomaticallyRelease() {
        var f=fixture();
        f.paid();
        f.purchases(21).fulfill("p1");
        f.core(30).freeze(new Reservation.Freeze("usage","freeze","a",new Quantity(100,0),"video",
                new SourceRef("usage","test","freeze"),null));
        refund(f);
        var result=purchases(f,41).reverse("r1");
        assertEquals(PurchaseReversal.State.WAIT_COORDINATION,result.state());
        assertEquals(100,result.shortfall().current().frozen().units());
        assertEquals(900,result.shortfall().current().remaining().units());
        assertEquals(new Quantity(900,0),f.core(41).balance("a"));
    }

    @Test void neverClaimedPurchaseAndGiftCanBeProvenUngrant() {
        var f=fixture();
        f.campaign(false,1000,3600);
        f.paid();
        f.marketing("p1",22);
        refund(f);
        assertEquals(PurchaseReversal.State.NOT_GRANTED,purchases(f,41).reverse("r1").state());
        assertEquals("NOT_GRANTED",marketing(f,42).reverse("r1").getFirst().state().name());
        assertEquals(new Quantity(0,0),f.core(42).balance("a"));
        assertEquals(0,f.core(42).assets("a").size());
        assertEquals(0,new SqliteRewardRepository(f.marketingDb,f.clock(42)).campaignRewardSummary("bonus").occupiedUnits());
    }

    @Test void activeMarketingClaimRemainsUnknownThenLateGrantIsRevoked() {
        var f=fixture();
        f.campaign(false,1000,3600);
        f.paid();
        f.marketing("p1",22);
        var fact=new BusinessEvent.FactIdentity("payments","p1");
        var repo=new SqliteRewardRepository(f.marketingDb,f.clock(23));
        var work=repo.begin(fact,"bonus");
        refund(f);
        assertEquals("WAIT_EXECUTION",marketing(f,41).reverse("r1").getFirst().state().name());
        var receipt=f.core(42).grant(PersistentRewardFulfillment.requestFor(work.plan()));
        repo.complete(fact,"bonus",receipt);
        repo.endAttempt(fact,"bonus",work.attemptId());
        assertEquals("REVOKED",marketing(f,43).reverse("r1").getFirst().state().name());
        assertEquals(new Quantity(0,0),f.core(43).balance("a"));
    }

    @Test void trackedReturnedPurchaseFailureCanBeProvenUngrant() {
        var f=fixture();
        f.paid();
        f.transition(AccountAction.RESTRICT,0,21);
        assertThrows(DomainException.class,()->f.purchases(22).fulfill("p1"));
        refund(f);
        assertEquals(PurchaseReversal.State.NOT_GRANTED,purchases(f,41).reverse("r1").state());
        assertEquals(new Quantity(0,0),f.core(41).balance("a"));
    }

    @Test void purchaseShortfallDoesNotBlockIndependentGiftReversal() {
        var f=fixture();
        f.campaign(false,1000,3600);
        f.paid();
        f.purchases(21).fulfill("p1");
        consume(f,100,22);
        f.marketing("p1",23);
        f.gift("p1",24,false);
        refund(f);
        assertEquals(PurchaseReversal.State.WAIT_COORDINATION,purchases(f,41).reverse("r1").state());
        assertEquals("REVOKED",marketing(f,42).reverse("r1").getFirst().state().name());
        assertEquals(new Quantity(900,0),f.core(42).balance("a"));
    }

    @Test void expiredGiftRetainsOriginalResponsibilityAndPurchaseCanRevoke() {
        var f=fixture();
        both(f);
        refund(f);
        long at=10+30L*24*3600+1;
        var gift=marketing(f,at).reverse("r1").getFirst();
        assertEquals("WAIT_COORDINATION",gift.state().name());
        assertEquals(200,gift.revocation().shortfall().current().expired().units());
        assertEquals(200,gift.responsibility().remaining().units());
        assertEquals(PurchaseReversal.State.REVOKED,purchases(f,at).reverse("r1").state());
        assertEquals(new Quantity(0,0),f.core(at).balance("a"));
    }

    @Test void allOriginalCampaignsCorrectedButUnaffectedOtherPaymentNotRevoked() {
        var f=fixture();
        f.campaign("bonus",false,1000,3600);
        f.campaign("other",false,1000,3600);
        f.paid();
        f.marketing("p1",22);
        f.gift("p1",23,false);
        var fact=new BusinessEvent.FactIdentity("payments","p1");
        new PersistentRewardFulfillment(new SqliteRewardRepository(f.marketingDb,f.clock(24)),f.core(24))
                .fulfill(fact,"other");
        consume(f,50,30);
        refund(f);
        f.order("o2","a",OWNER);
        f.pay("p2","m2","o2",10,41,PRICE);
        f.purchases(42).fulfill("p2");
        var results=marketing(f,43).reverse("r1");
        assertEquals(2,results.size());
        assertEquals(1,results.stream().filter(x->x.state()==RechargeMarketingReversal.State.REVOKED).count());
        assertEquals(1,results.stream().filter(x->x.state()==RechargeMarketingReversal.State.WAIT_COORDINATION).count());
        assertEquals(new Quantity(1150,0),f.core(43).balance("a"));
    }

    @Test void existingExplicitPartialGiftCorrectionNeverTriggersAutomaticRemainder() {
        var f=fixture();
        both(f);
        consume(f,50,30);
        refund(f);
        var waiting=marketing(f,41).reverse("r1").getFirst();
        assertEquals(RechargeMarketingReversal.State.WAIT_COORDINATION,waiting.state());
        var schema=io.github.valuetodays.points.marketing.application.PersistentRewardCorrection.PARTIAL_SCHEMA;
        var repo=new SqliteRewardRepository(f.marketingDb,f.clock(42));
        var validator=new io.github.valuetodays.points.marketing.application.BusinessEventValidator(
                (source,event)->"operator".equals(source),f.clock(42),java.util.List.of(schema));
        var correction=new io.github.valuetodays.points.marketing.application.PersistentRewardCorrection(validator,repo,f.core(42));
        var submission=new io.github.valuetodays.points.marketing.domain.EventSubmission("partial-message",schema.factDomain(),
                "partial-id",schema.eventType(),1,T.plusSeconds(42),"operator-1","4:user1:u","a",
                java.util.Map.of("originalDomain","payments","originalFact","p1","campaign","bonus","units",20L,"scale",0L,
                        "reason","explicit approval fixture"));
        correction.receivePartialAuthorization("operator",submission);
        correction.revokePartial(new BusinessEvent.FactIdentity(schema.factDomain(),"partial-id"));
        var later=marketing(f,43).reverse("r1").getFirst();
        assertEquals(RechargeMarketingReversal.State.WAIT_COORDINATION,later.state());
        assertEquals("PARTIAL_REVOCATION_RECORDED",later.blocker());
        assertEquals(180,later.responsibility().remaining().units());
        assertEquals(new Quantity(1130,0),f.core(43).balance("a"));
        assertEquals(200,repo.campaignRewardSummary("bonus").occupiedUnits());
    }

    @Test void onlyMatchedRefundAuthorizesReversal() {
        var f=fixture();
        both(f);
        assertEquals("REFUND_NOT_FOUND",assertThrows(RechargeException.class,()->purchases(f,30).reverse("r1")).code());
        new RechargeRefundService(f.recharge(),f.clock(40),"trusted"::equals,
                new SqliteRewardRepository(f.marketingDb,f.clock(40))::fenceFact)
                .confirm("trusted","m",new RefundFact("r1","p1",new Money("CNY",1,2),T.plusSeconds(35)));
        assertEquals("REFUND_NOT_MATCHED",assertThrows(RechargeException.class,()->purchases(f,41).reverse("r1")).code());
        assertEquals("REFUND_NOT_MATCHED",assertThrows(RechargeException.class,()->marketing(f,41).reverse("r1")).code());
        assertEquals(new Quantity(1200,0),f.core(41).balance("a"));
    }
}
