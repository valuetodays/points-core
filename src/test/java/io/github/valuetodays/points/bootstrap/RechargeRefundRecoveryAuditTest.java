package io.github.valuetodays.points.bootstrap;

import io.github.valuetodays.points.domain.Quantity;
import io.github.valuetodays.points.marketing.infrastructure.SqliteRewardRepository;
import io.github.valuetodays.points.recharge.application.*;
import io.github.valuetodays.points.recharge.domain.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.sql.DriverManager;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.valuetodays.points.bootstrap.RechargeMarketingIntegrationTest.*;
import static io.github.valuetodays.points.bootstrap.RechargeRevocationIntegrationTest.*;

class RechargeRefundRecoveryAuditTest {
    @TempDir Path temp;
    Fixture fixture() { return new Fixture(temp.resolve("recovery")); }
    RechargeRefundService refunds(Fixture f) {
        return new RechargeRefundService(f.recharge(),f.clock(40),"trusted"::equals,
                new SqliteRewardRepository(f.marketingDb,f.clock(40))::fenceFact);
    }
    RefundFact fact() { return new RefundFact("r1","p1",PRICE,T.plusSeconds(35)); }
    RechargeRefundAudit audit(Fixture f) {
        return new RechargeRefundAudit(f.recharge(),new SqliteRewardRepository(f.marketingDb,f.clock(45)),f.core(45));
    }
    static void sql(Path path,String statement) throws Exception {
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+path); var s=c.createStatement()) {
            s.execute(statement);
        }
    }
    static void failInsert(Path path,String table) throws Exception {
        sql(path,"CREATE TRIGGER injected_failure BEFORE INSERT ON "+table+" BEGIN SELECT RAISE(ABORT,'injected'); END");
    }
    static void repair(Path path) throws Exception {
        sql(path,"DROP TRIGGER injected_failure");
    }
    @Test void marketingFenceFailureRetainsTrustedFact() throws Exception {
        var f=fixture();
        both(f);
        var service=refunds(f);
        failInsert(f.marketingDb,"marketing_reward_fact_fence");
        assertThrows(RuntimeException.class,()->service.confirm("trusted","m",fact()));
        assertEquals(RefundReceipt.Outcome.MATCHED,service.refund("r1").outcome());
        var waiting=audit(f).audit("p1");
        assertEquals(RechargeRefundAudit.Status.WAITING,waiting.status(),waiting.findings().toString());
        assertFalse(waiting.marketingFenced());
        assertFalse(waiting.responsibilitySettled());
        repair(f.marketingDb);
        service.resumeFence("r1");
        assertTrue(audit(f).audit("p1").fenceAcknowledged());
        purchases(f,41).reverse("r1");
        marketing(f,42).reverse("r1");
        var done=audit(f).audit("p1");
        assertEquals(RechargeRefundAudit.Status.MATCHED,done.status(),done.findings().toString());
        assertTrue(done.responsibilitySettled());
        assertEquals(new Quantity(0,0),f.core(45).balance("a"));
    }
    @Test void pendingFenceDoesNotProveOldMarketingPlanUngrant() throws Exception {
        var f=fixture();
        f.campaign(false,1000,3600);
        f.paid();
        f.marketing("p1",22);
        var service=refunds(f);
        failInsert(f.marketingDb,"marketing_reward_fact_fence");
        assertThrows(RuntimeException.class,()->service.confirm("trusted","m",fact()));
        assertEquals("PAYMENT_REFUNDED",assertThrows(RechargeException.class,()->f.purchases(41).fulfill("p1")).code());
        assertEquals("PAYMENT_REFUNDED",assertThrows(RechargeException.class,()->f.marketing("p1",41)).code());
        assertFalse(audit(f).audit("p1").responsibilitySettled());
        // An independent marketing writer can still claim while its durable fence
        // cannot be installed. Preserve that genuine receipt; do not infer absence.
        f.gift("p1",42,false);
        repair(f.marketingDb);
        service.resumeFence("r1");
        assertEquals(PurchaseReversal.State.NOT_GRANTED,purchases(f,43).reverse("r1").state());
        assertEquals(RechargeMarketingReversal.State.REVOKED,marketing(f,44).reverse("r1").getFirst().state());
        assertTrue(audit(f).audit("p1").responsibilitySettled());
    }
    @Test void fenceAckFailureReplaysWithoutChangingFact() throws Exception {
        var f=fixture();
        both(f);
        var service=refunds(f);
        failInsert(f.rechargeDb,"recharge_refund_fence");
        assertThrows(RuntimeException.class,()->service.confirm("trusted","m",fact()));
        var first=service.refund("r1");
        var waiting=audit(f).audit("p1");
        assertTrue(waiting.marketingFenced());
        assertFalse(waiting.fenceAcknowledged());
        assertEquals(RechargeRefundAudit.Status.WAITING,waiting.status());
        repair(f.rechargeDb);
        assertEquals(first,service.confirm("trusted","alias",fact()));
        assertTrue(audit(f).audit("p1").fenceAcknowledged());
    }
    @Test void purchaseCoreCommitWithoutLocalReceiptRecoversExactlyOnce() throws Exception {
        var f=fixture();
        both(f);
        refund(f);
        failInsert(f.rechargeDb,"recharge_purchase_reversal");
        assertThrows(RuntimeException.class,()->purchases(f,41).reverse("r1"));
        assertEquals(new Quantity(200,0),f.core(42).balance("a"));
        var report=audit(f).audit("p1");
        assertEquals(RechargeRefundAudit.Status.ANOMALY,report.status());
        assertEquals(report,audit(f).audit("p1"));
        assertTrue(purchases(f,42).result("r1").isEmpty());
        repair(f.rechargeDb);
        assertEquals(PurchaseReversal.State.REVOKED,purchases(f,43).reverse("r1").state());
        marketing(f,44).reverse("r1");
        assertTrue(audit(f).audit("p1").responsibilitySettled());
    }
    @Test void marketingCoreCommitWithoutLocalReceiptRecoversExactlyOnce() throws Exception {
        var f=fixture();
        both(f);
        refund(f);
        purchases(f,41).reverse("r1");
        failInsert(f.marketingDb,"marketing_reward_revocation");
        assertThrows(RuntimeException.class,()->marketing(f,42).reverse("r1"));
        assertEquals(new Quantity(0,0),f.core(43).balance("a"));
        var report=audit(f).audit("p1");
        assertEquals(RechargeRefundAudit.Status.ANOMALY,report.status());
        assertTrue(report.findings().stream().anyMatch(x->x.code().equals("MARKETING_REVOCATION_UNRECORDED")));
        assertEquals(report,audit(f).audit("p1"));
        repair(f.marketingDb);
        assertEquals(RechargeMarketingReversal.State.REVOKED,marketing(f,44).reverse("r1").getFirst().state());
        assertTrue(audit(f).audit("p1").responsibilitySettled());
    }
    @Test void orphanFenceIsNotMonetaryRefundEvidence() {
        var f=fixture();
        both(f);
        new SqliteRewardRepository(f.marketingDb,f.clock(40)).fenceFact(
                new io.github.valuetodays.points.marketing.domain.BusinessEvent.FactIdentity("payments","p1"));
        var report=audit(f).audit("p1");
        assertEquals(RechargeRefundAudit.Status.ANOMALY,report.status());
        assertFalse(report.responsibilitySettled());
        assertTrue(report.findings().stream().anyMatch(x->x.code().equals("ORPHAN_MARKETING_FENCE")));
        refund(f);
        purchases(f,41).reverse("r1");
        marketing(f,42).reverse("r1");
        assertTrue(audit(f).audit("p1").responsibilitySettled());
    }
    @Test void mismatchedRecordedReceiptIsReportedWithoutRepair() throws Exception {
        var f=fixture();
        both(f);
        refund(f);
        purchases(f,41).reverse("r1");
        marketing(f,42).reverse("r1");
        assertTrue(audit(f).audit("p1").responsibilitySettled());
        sql(f.rechargeDb,"UPDATE recharge_purchase_reversal SET receipt_id='wrong' WHERE refund_id='r1'");
        var report=audit(f).audit("p1");
        assertEquals(RechargeRefundAudit.Status.ANOMALY,report.status());
        assertFalse(report.responsibilitySettled());
        assertTrue(report.findings().stream().anyMatch(x->x.code().equals("PURCHASE_REVOCATION_MISMATCH")));
        assertEquals("wrong",purchases(f,45).result("r1").orElseThrow().receiptId());
        assertEquals(new Quantity(0,0),f.core(45).balance("a"));
    }
    @Test void shortageIsConsistentButNotSettled() {
        var f=fixture();
        f.paid();
        f.purchases(21).fulfill("p1");
        consume(f,100,30);
        refund(f);
        purchases(f,41).reverse("r1");
        marketing(f,42).reverse("r1");
        var report=audit(f).audit("p1");
        assertEquals(RechargeRefundAudit.Status.MATCHED,report.status(),report.findings().toString());
        assertFalse(report.responsibilitySettled());
        assertEquals(new Quantity(900,0),f.core(45).balance("a"));
    }
    @Test void anomalousPaymentAndRefundRemainVisibleWithoutCorrection() {
        var f=fixture();
        f.setup();
        f.pay("p1","m1","unknown",10,20,PRICE);
        var receipt=refunds(f).confirm("trusted","m",fact());
        assertEquals(RefundReceipt.Outcome.ORIGINAL_PAYMENT_NOT_ACCEPTED,receipt.outcome());
        var report=audit(f).audit("p1");
        assertEquals(RechargeRefundAudit.Status.ANOMALY,report.status());
        assertFalse(report.responsibilitySettled());
        assertFalse(report.marketingFenced());
        assertEquals(java.util.List.of(receipt),report.refunds());
        assertEquals(new Quantity(0,0),f.core(45).balance("a"));
    }
    @Test void earlyRefundRequiresFenceAcknowledgement() {
        var f=fixture();
        f.setup();
        f.order("o1","a",OWNER);
        var service=refunds(f);
        assertEquals(RefundReceipt.Outcome.WAITING_PAYMENT,service.confirm("trusted","m",fact()).outcome());
        assertEquals(RechargeRefundAudit.Status.WAITING,audit(f).audit("p1").status());
        f.pay("p1","m1","o1",10,20,PRICE);
        service.resumeFence("r1");
        assertEquals(PurchaseReversal.State.NOT_GRANTED,purchases(f,41).reverse("r1").state());
        assertTrue(audit(f).audit("p1").responsibilitySettled());
    }
}
