package io.github.valuetodays.points.bootstrap;

import io.github.valuetodays.points.application.*;
import io.github.valuetodays.points.infrastructure.SqliteGrantStore;
import io.github.valuetodays.points.marketing.application.*;
import io.github.valuetodays.points.marketing.domain.*;
import io.github.valuetodays.points.marketing.infrastructure.SqliteRewardRepository;
import io.github.valuetodays.points.recharge.application.*;
import io.github.valuetodays.points.recharge.domain.*;
import io.github.valuetodays.points.referral.application.*;
import io.github.valuetodays.points.referral.domain.RegistrationQualification.Role;
import io.github.valuetodays.points.referral.infrastructure.SqliteReferralRepository;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import static org.junit.jupiter.api.Assertions.*;

/** Test-only gates immediately after the real persisted claim, never inside a DB transaction. */
final class CrossRefundScenarios {
    private CrossRefundScenarios() {}

    static String auditPair(SqliteReferralRepository ref,RechargeRepository rch,SqliteRewardRepository rewards,
                            GrantService core,String payment) {
        var recharge=new RechargeRefundAudit(rch,rewards,core).audit(payment);
        var referral=new ReferralRewardAudit(ref,rch,rewards,core).payment(payment);
        assertEquals(recharge,new RechargeRefundAudit(rch,rewards,core).audit(payment));
        assertEquals(referral,new ReferralRewardAudit(ref,rch,rewards,core).payment(payment));
        return "PAIR|"+recharge.status()+"|"+recharge.responsibilitySettled()+"|"+
                referral.status()+"|"+referral.refundResponsibilitySettled();
    }

    static String race(SqliteReferralRepository ref,RechargeRepository rch,Path rchDb,
                       Path marketingDb,SqliteGrantStore store,Clock clock,String payment,Money price) {
        var rewards=new SqliteRewardRepository(marketingDb,clock);
        var core=new GrantService(store,clock);
        var lateCore=new GrantService(store,Clock.offset(clock,Duration.ofSeconds(1)));
        var gift=new BusinessEvent.FactIdentity("payments",payment);
        var inviter=new BusinessEvent.FactIdentity("referral.first-recharge","INVITER:"+payment);
        var invitee=new BusinessEvent.FactIdentity("referral.first-recharge","INVITEE:"+payment);
        var claimed=new CountDownLatch(3);
        var release=new CountDownLatch(1);
        var purchaseGate=new PurchaseGate(rch,claimed,release);
        var giftGate=new RewardGate(new SqliteRewardRepository(marketingDb,clock),claimed,release);
        var inviterGate=new RewardGate(new SqliteRewardRepository(marketingDb,clock),claimed,release);
        // Actual writes fail after core commit; no synthetic receipt or direct state mutation.
        sql(rchDb,"CREATE TRIGGER cross_fail_purchase BEFORE UPDATE ON recharge_purchase "+
                "WHEN NEW.state='SUCCEEDED' BEGIN SELECT RAISE(ABORT,'cross completion fault'); END");
        sql(marketingDb,"CREATE TRIGGER cross_fail_reward BEFORE INSERT ON marketing_reward_completion "+
                "BEGIN SELECT RAISE(ABORT,'cross completion fault'); END");
        String result;
        try (var pool=Executors.newFixedThreadPool(3)) {
            var purchase=pool.submit(()->assertThrows(RuntimeException.class,
                    ()->new RechargePurchaseService(purchaseGate,lateCore).fulfill(payment)));
            var giftWork=pool.submit(()->assertThrows(RuntimeException.class,
                    ()->new PersistentRewardFulfillment(giftGate,lateCore).fulfill(gift,"gift")));
            var inviterWork=pool.submit(()->assertThrows(RuntimeException.class,
                    ()->new PersistentRewardFulfillment(inviterGate,lateCore).fulfill(inviter,"pa")));
            try {
                await(claimed);
                var purchases=new RechargePurchaseService(rch,core);
                var request=purchases.purchase(payment).request();
                assertEquals(PurchaseWork.State.UNKNOWN,purchases.purchase(payment).state());
                assertTrue(rch.<Boolean>read(tx->tx.purchaseActive(payment)));
                assertTrue(core.findGrant(request.caller(),request.requestId()).isEmpty());
                for (var fact:List.of(gift,inviter)) {
                    var campaign=fact.equals(gift)?"gift":"pa";
                    var selection=rewards.auditSnapshot(fact,campaign).selection();
                    assertEquals(RewardIntakeResult.State.UNKNOWN,selection.state());
                    var rewardRequest=PersistentRewardFulfillment.requestFor(selection.plan());
                    assertTrue(core.findGrant(rewardRequest.caller(),rewardRequest.requestId()).isEmpty());
                }
                var refund=new RechargeRefundService(rch,clock,"trusted"::equals,new ReferralRefundFence(rewards))
                        .confirm("trusted","r-"+payment,new RefundFact("r-"+payment,payment,price,clock.instant()));
                assertEquals(RefundReceipt.Outcome.MATCHED,refund.outcome());
                assertTrue(new ReferralRefundFence(rewards).status(payment).complete());
                assertTrue(rch.<Boolean>read(tx->tx.refundFenceAcknowledged("r-"+payment)));
                var purchaseResult=new RechargePurchaseReversal(rch,core).reverse("r-"+payment);
                var giftResult=new RechargeMarketingReversal(rch,rewards,core,clock).reverse("r-"+payment).getFirst();
                var reversal=new ReferralRefundReversal(rch,rewards,core,clock);
                var inviterResult=reversal.reverse("r-"+payment,Role.INVITER).getFirst();
                var inviteeResult=reversal.reverse("r-"+payment,Role.INVITEE).getFirst();
                assertEquals("PAYMENT_REFUNDED",assertThrows(RechargeException.class,
                        ()->purchases.fulfill(payment)).code());
                var fulfill=new PersistentRewardFulfillment(rewards,core);
                assertEquals("REWARD_CORRECTED",assertThrows(EventException.class,
                        ()->fulfill.fulfill(gift,"gift")).code());
                assertEquals("REWARD_CORRECTED",assertThrows(EventException.class,
                        ()->fulfill.fulfill(inviter,"pa")).code());
                assertEquals("REWARD_CORRECTED",assertThrows(EventException.class,
                        ()->fulfill.fulfill(invitee,"pb")).code());
                var rchAudit=new RechargeRefundAudit(rch,rewards,core).audit(payment);
                var refAudit=new ReferralRewardAudit(ref,rch,rewards,core).payment(payment);
                assertFalse(rchAudit.responsibilitySettled());
                assertFalse(refAudit.refundResponsibilitySettled());
                result="RACE|"+refund.outcome()+"|"+purchaseResult.state()+"|"+giftResult.state()+"|"+
                        inviterResult.state()+"|"+inviteeResult.state()+"|"+rchAudit.status()+"|"+refAudit.status();
            } finally {
                release.countDown();
            }
            for (var worker:List.of(purchase,giftWork,inviterWork)) {
                assertNotNull(worker.get(15,TimeUnit.SECONDS));
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AssertionError(ex);
        } catch (ExecutionException | TimeoutException ex) {
            throw new AssertionError(ex);
        } finally {
            sql(rchDb,"DROP TRIGGER cross_fail_purchase");
            sql(marketingDb,"DROP TRIGGER cross_fail_reward");
        }
        var work=new RechargePurchaseService(rch,lateCore).purchase(payment);
        assertEquals(PurchaseWork.State.UNKNOWN,work.state());
        assertFalse(rch.<Boolean>read(tx->tx.purchaseActive(payment)));
        assertEquals(work.request(),lateCore.findGrant(work.request().caller(),work.request().requestId()).orElseThrow().request());
        assertUnlinkedGrant(rewards,lateCore,gift,"gift");
        assertUnlinkedGrant(rewards,lateCore,inviter,"pa");
        var pending=rewards.auditSnapshot(invitee,"pb");
        assertEquals(RewardIntakeResult.State.FAILED_FINAL,pending.selection().state());
        var never=PersistentRewardFulfillment.requestFor(pending.selection().plan());
        assertTrue(lateCore.findGrant(never.caller(),never.requestId()).isEmpty());
        return result;
    }

    private static void assertUnlinkedGrant(SqliteRewardRepository rewards,GrantService core,
                                            BusinessEvent.FactIdentity fact,String campaign) {
        var snapshot=rewards.auditSnapshot(fact,campaign);
        assertEquals(RewardIntakeResult.State.UNKNOWN,snapshot.selection().state());
        assertNull(snapshot.completion());
        var request=PersistentRewardFulfillment.requestFor(snapshot.selection().plan());
        assertEquals(request,core.findGrant(request.caller(),request.requestId()).orElseThrow().request());
    }

    static String fault(RechargeRepository rch,Path rchDb,Path marketingDb,GrantService core,
                        Clock clock,String payment,String target) {
        var rewards=new SqliteRewardRepository(marketingDb,clock);
        var refund="r-"+payment;
        Correction.Revoke request;
        if ("purchase".equals(target)) {
            var work=new RechargePurchaseService(rch,core).purchase(payment);
            var grant=core.findGrant(work.request().caller(),work.request().requestId()).orElseThrow();
            request=RechargePurchaseReversal.requestFor(work,grant,refund);
            assertTrue(core.findRevocation(request.caller(),request.requestId()).isEmpty());
            sql(rchDb,"CREATE TRIGGER cross_fail_revoke BEFORE INSERT ON recharge_purchase_reversal "+
                    "BEGIN SELECT RAISE(ABORT,'cross revoke fault'); END");
            try {
                assertThrows(RuntimeException.class,()->new RechargePurchaseReversal(rch,core).reverse(refund));
                assertTrue(new RechargePurchaseReversal(rch,core).result(refund).isEmpty());
            } finally {
                sql(rchDb,"DROP TRIGGER cross_fail_revoke");
            }
        } else {
            var fact=switch(target) {
                case "gift" -> new BusinessEvent.FactIdentity("payments",payment);
                case "inviter" -> new BusinessEvent.FactIdentity("referral.first-recharge","INVITER:"+payment);
                default -> throw new IllegalArgumentException("Unknown fault target:"+target);
            };
            var campaign="gift".equals(target)?"gift":"pa";
            var snapshot=rewards.auditSnapshot(fact,campaign);
            request=PersistentRewardCorrection.fullRequestFor(snapshot.selection().plan(),snapshot.completion());
            assertTrue(core.findRevocation(request.caller(),request.requestId()).isEmpty());
            sql(marketingDb,"CREATE TRIGGER cross_fail_revoke BEFORE INSERT ON marketing_reward_revocation "+
                    "BEGIN SELECT RAISE(ABORT,'cross revoke fault'); END");
            try {
                if ("gift".equals(target)) {
                    assertThrows(EventException.class,()->new RechargeMarketingReversal(rch,rewards,core,clock).reverse(refund));
                } else {
                    assertThrows(EventException.class,()->new ReferralRefundReversal(rch,rewards,core,clock).reverse(refund,Role.INVITER));
                }
                assertNull(rewards.readFullRevocation(fact,campaign));
            } finally {
                sql(marketingDb,"DROP TRIGGER cross_fail_revoke");
            }
        }
        var receipt=core.findRevocation(request.caller(),request.requestId()).orElseThrow();
        assertEquals(request,receipt.request());
        assertEquals(1,receipt.effects().size());
        return "CORE_REVOKED_UNRECORDED|"+target+"|"+receipt.effects().getFirst().quantity().units();
    }

    private static void sql(Path path,String statement) {
        try (var connection=DriverManager.getConnection("jdbc:sqlite:"+path);var st=connection.createStatement()) {
            st.execute(statement);
        } catch (SQLException ex) {
            throw new AssertionError(ex);
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(15,TimeUnit.SECONDS),"Timed out waiting for cross-domain test gate");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AssertionError(ex);
        }
    }

    private record PurchaseGate(RechargeRepository delegate,CountDownLatch claimed,CountDownLatch release,
                                AtomicBoolean first) implements RechargeRepository {
        PurchaseGate(RechargeRepository delegate,CountDownLatch claimed,CountDownLatch release) {
            this(delegate,claimed,release,new AtomicBoolean(true));
        }
        public <T> T read(Function<Session,T> action) {return delegate.read(action);}
        public <T> T write(Function<Session,T> action) {
            T result=delegate.write(action);
            if (first.compareAndSet(true,false)) {
                claimed.countDown();
                await(release);
            }
            return result;
        }
    }

    private record RewardGate(RewardFulfillmentRepository delegate,CountDownLatch claimed,
                              CountDownLatch release) implements RewardFulfillmentRepository {
        public Work begin(BusinessEvent.FactIdentity fact,String campaign) {
            var work=delegate.begin(fact,campaign);
            claimed.countDown();
            await(release);
            return work;
        }
        public Work resume(BusinessEvent.FactIdentity fact,String campaign) {return delegate.resume(fact,campaign);}
        public void endAttempt(BusinessEvent.FactIdentity fact,String campaign,String attempt) {
            delegate.endAttempt(fact,campaign,attempt);
        }
        public Termination fenceExpired(BusinessEvent.FactIdentity fact,String campaign) {
            return delegate.fenceExpired(fact,campaign);
        }
        public RewardIntakeResult.State confirmFencedUngrant(BusinessEvent.FactIdentity fact,String campaign) {
            return delegate.confirmFencedUngrant(fact,campaign);
        }
        public void complete(BusinessEvent.FactIdentity fact,String campaign,GrantReceipt receipt) {
            delegate.complete(fact,campaign,receipt);
        }
    }
}
