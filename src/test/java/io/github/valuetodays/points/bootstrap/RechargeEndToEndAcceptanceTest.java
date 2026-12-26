package io.github.valuetodays.points.bootstrap;

import io.github.valuetodays.points.application.*;
import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.infrastructure.SqliteGrantStore;
import io.github.valuetodays.points.marketing.infrastructure.SqliteRewardRepository;
import io.github.valuetodays.points.recharge.application.*;
import io.github.valuetodays.points.recharge.domain.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.valuetodays.points.bootstrap.RechargeMarketingIntegrationTest.*;
import static io.github.valuetodays.points.bootstrap.RechargeRevocationIntegrationTest.*;

class RechargeEndToEndAcceptanceTest {
    @TempDir Path temp;
    Fixture fixture() { return new Fixture(temp.resolve("acceptance")); }
    static Quantity q(long units) { return new Quantity(units,0); }
    static LedgerService ledger(Fixture f,long at) {
        return new LedgerService(new SqliteGrantStore(f.coreDb),f.clock(at));
    }
    static RechargeRefundAudit.Report audit(Fixture f,long at,String payment) {
        return new RechargeRefundAudit(f.recharge(),new SqliteRewardRepository(f.marketingDb,f.clock(at)),f.core(at)).audit(payment);
    }
    static AssetSnapshot batch(AccountSnapshot snapshot,String id) {
        return snapshot.assets().stream().filter(x->x.batch().id().equals(id)).findFirst().orElseThrow();
    }
    static void assertRevoke(LedgerService l,GrantReceipt original,String receiptId,long units) {
        var tx=l.detail("a",new Ledger.Ref(Ledger.Type.REVOKE,receiptId)).orElseThrow();
        assertEquals(new Ledger.Ref(Ledger.Type.GRANT,original.id()),tx.original());
        assertEquals(1,tx.details().size());
        assertEquals(original.batches().getFirst().id(),tx.details().getFirst().batchId());
        assertEquals(units,tx.details().getFirst().units());
        assertEquals(Ledger.Effect.REVOKE_AVAILABLE,tx.details().getFirst().effect());
    }

    @Test void originalContractFullRefundLedgerAndNewPurchaseAfterReopen() {
        var f=fixture();
        f.setup();
        f.campaign(true,1000,3600);
        f.order("o1","a",OWNER);
        var newPrice=new Money("CNY",15000,2);
        f.orders(5).revisePackage("ops","revision","p",newPrice,q(1500));
        assertEquals(PRICE,f.orders(6).order("app","o1").price());
        assertEquals(q(1000),f.orders(6).order("app","o1").points());

        var paid=f.pay("p1","m1","o1",10,20,PRICE);
        assertTrue(paid.first());
        assertEquals(PaymentReceipt.Outcome.ACCEPTED,paid.outcome());
        assertEquals(q(0),f.core(20).balance("a"));
        var purchase=f.purchases(21).fulfill("p1");
        f.marketing("p1",22);
        var gift=f.gift("p1",23,false);
        assertEquals(q(1200),f.core(24).balance("a"));

        refund(f);
        assertEquals(q(1200),f.core(40).balance("a"));
        var p=purchases(f,41).reverse("r1");
        var g=marketing(f,42).reverse("r1").getFirst();
        assertEquals(PurchaseReversal.State.REVOKED,p.state());
        assertEquals(RechargeMarketingReversal.State.REVOKED,g.state());
        assertEquals(p,purchases(f,43).reverse("r1"));
        assertEquals(g,marketing(f,44).reverse("r1").getFirst());
        assertEquals(paid,f.pay("p1","alias","o1",10,45,PRICE));
        assertEquals(purchase,f.purchases(45).recover("p1"));
        assertEquals(gift,f.gift("p1",46,true));
        var result=audit(f,47,"p1");
        assertEquals(RechargeRefundAudit.Status.MATCHED,result.status(),result.findings().toString());
        assertTrue(result.responsibilitySettled());
        assertEquals(PRICE,result.order().price());
        assertEquals(q(1000),result.purchaseCoreRevoked());
        assertEquals(q(200),result.marketing().getFirst().coreRevoked());
        var l=ledger(f,47);
        assertEquals(Ledger.Status.PASS,l.audit("a").status());
        assertEquals(q(1200),l.historical("a",T.plusSeconds(24)).available());
        assertEquals(q(0),l.historical("a",T.plusSeconds(47)).available());
        assertEquals(4,l.page(new Ledger.Filter("a")).transactions().size());
        assertRevoke(l,purchase,p.receiptId(),1000);
        assertRevoke(l,gift,g.revocation().receiptId(),200);

        var next=f.orders(50).createOrder("app","o2","o2","p",OWNER,"a");
        assertEquals(newPrice,next.price());
        assertEquals(q(1500),next.points());
        var second=f.pay("p2","m2","o2",51,52,newPrice);
        assertFalse(second.first());
        assertTrue(f.marketing("p2",53).selections().isEmpty());
        var later=f.purchases(54).fulfill("p2");
        assertEquals(p,purchases(f,55).reverse("r1"));
        assertEquals(g,marketing(f,56).reverse("r1").getFirst());
        var after=ledger(f,57);
        assertEquals(Ledger.Status.PASS,after.audit("a").status());
        assertEquals(5,after.page(new Ledger.Filter("a")).transactions().size());
        var snapshot=after.historical("a",T.plusSeconds(57));
        assertEquals(q(1500),snapshot.available());
        assertEquals(q(1000),batch(snapshot,purchase.batches().getFirst().id()).revoked());
        assertEquals(q(200),batch(snapshot,gift.batches().getFirst().id()).revoked());
        assertEquals(q(1500),batch(snapshot,later.batches().getFirst().id()).available());
        assertTrue(audit(f,57,"p1").responsibilitySettled());
    }

    @Test void giftConsumptionRefundShortageAndLaterPurchaseRemainDistinctInLedger() {
        var f=fixture();
        f.campaign(true,1000,3600);
        f.paid();
        var purchase=f.purchases(21).fulfill("p1");
        f.marketing("p1",22);
        var gift=f.gift("p1",23,false);
        var consume=f.core(30).consume(new ConsumptionRequest("usage","video:1","a",q(50),"video",
                new SourceRef("usage","test","video:1")));
        assertEquals(gift.batches().getFirst().id(),consume.allocations().getFirst().batchId());
        refund(f);
        var p=purchases(f,41).reverse("r1");
        var g=marketing(f,42).reverse("r1").getFirst();
        assertEquals(PurchaseReversal.State.REVOKED,p.state());
        assertEquals(RechargeMarketingReversal.State.WAIT_COORDINATION,g.state());
        assertEquals(q(200),g.responsibility().remaining());
        assertEquals(q(50),g.revocation().shortfall().current().consumed());
        assertEquals(q(150),g.revocation().shortfall().current().remaining());
        var report=audit(f,43,"p1");
        assertEquals(RechargeRefundAudit.Status.MATCHED,report.status(),report.findings().toString());
        assertFalse(report.responsibilitySettled());

        f.orders(44).createOrder("app","o2","o2","p",OWNER,"a");
        assertFalse(f.pay("p2","m2","o2",45,46,PRICE).first());
        assertTrue(f.marketing("p2",47).selections().isEmpty());
        var later=f.purchases(48).fulfill("p2");
        assertEquals(p,purchases(f,49).reverse("r1"));
        assertEquals(g,marketing(f,50).reverse("r1").getFirst());
        assertEquals(report,audit(f,51,"p1"));
        var l=ledger(f,51);
        assertEquals(Ledger.Status.PASS,l.audit("a").status());
        var page=l.page(new Ledger.Filter("a"));
        assertEquals(5,page.transactions().size());
        assertEquals(Set.of(purchase.id(),gift.id(),later.id()),page.transactions().stream()
                .filter(x->x.ref().type()==Ledger.Type.GRANT).map(x->x.ref().id()).collect(Collectors.toSet()));
        assertEquals(1,page.transactions().stream().filter(x->x.ref().type()==Ledger.Type.REVOKE).count());
        assertRevoke(l,purchase,p.receiptId(),1000);
        var usage=l.detail("a",new Ledger.Ref(Ledger.Type.CONSUME,consume.id())).orElseThrow();
        assertEquals(gift.batches().getFirst().id(),usage.details().getFirst().batchId());
        assertEquals(50,usage.details().getFirst().units());
        assertEquals(q(1150),l.historical("a",T.plusSeconds(31)).available());
        assertEquals(q(150),l.historical("a",T.plusSeconds(43)).available());
        var snapshot=l.historical("a",T.plusSeconds(51));
        assertEquals(q(1150),snapshot.available());
        assertEquals(q(1000),batch(snapshot,purchase.batches().getFirst().id()).revoked());
        assertEquals(q(50),batch(snapshot,gift.batches().getFirst().id()).consumed());
        assertEquals(q(150),batch(snapshot,gift.batches().getFirst().id()).available());
        assertEquals(q(0),batch(snapshot,gift.batches().getFirst().id()).revoked());
        assertEquals(q(1000),batch(snapshot,later.batches().getFirst().id()).available());
        assertEquals(q(0),batch(snapshot,later.batches().getFirst().id()).revoked());
    }
    @Test void frozenGiftRemainsFrozenAndOriginalPurchaseCanBeReversed() {
        var f=fixture();
        f.campaign(true,1000,3600);
        f.paid();
        var purchase=f.purchases(21).fulfill("p1");
        f.marketing("p1",22);
        var gift=f.gift("p1",23,false);
        var freeze=f.core(30).freeze(new Reservation.Freeze("usage","freeze:gift","a",q(70),"video",
                new SourceRef("usage","test","freeze:gift"),null));
        assertEquals(gift.batches().getFirst().id(),freeze.allocations().getFirst().batchId());
        refund(f);
        var p=purchases(f,41).reverse("r1");
        var g=marketing(f,42).reverse("r1").getFirst();
        assertEquals(PurchaseReversal.State.REVOKED,p.state());
        assertEquals(RechargeMarketingReversal.State.WAIT_COORDINATION,g.state());
        assertEquals(q(70),g.revocation().shortfall().current().frozen());
        assertEquals(q(130),g.revocation().shortfall().current().remaining());
        assertEquals(q(200),g.responsibility().remaining());
        assertEquals(g,marketing(f,43).reverse("r1").getFirst());
        var report=audit(f,44,"p1");
        assertEquals(RechargeRefundAudit.Status.MATCHED,report.status(),report.findings().toString());
        assertFalse(report.responsibilitySettled());
        var l=ledger(f,44);
        assertEquals(Ledger.Status.PASS,l.audit("a").status());
        assertEquals(4,l.page(new Ledger.Filter("a")).transactions().size());
        assertRevoke(l,purchase,p.receiptId(),1000);
        var snapshot=l.historical("a",T.plusSeconds(44));
        assertEquals(q(130),snapshot.available());
        assertEquals(q(70),snapshot.frozen());
        assertEquals(q(70),batch(snapshot,gift.batches().getFirst().id()).frozen());
        assertEquals(q(0),batch(snapshot,gift.batches().getFirst().id()).revoked());
    }
}
