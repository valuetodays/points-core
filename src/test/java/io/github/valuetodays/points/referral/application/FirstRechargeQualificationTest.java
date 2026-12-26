package io.github.valuetodays.points.referral.application;

import io.github.valuetodays.points.application.*;
import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.infrastructure.SqliteGrantStore;
import io.github.valuetodays.points.recharge.application.*;
import io.github.valuetodays.points.recharge.domain.*;
import io.github.valuetodays.points.recharge.infrastructure.SqliteRechargeRepository;
import io.github.valuetodays.points.referral.domain.*;
import io.github.valuetodays.points.referral.infrastructure.SqliteReferralRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.time.*;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.valuetodays.points.referral.domain.FirstRechargeObservation.Outcome.*;

class FirstRechargeQualificationTest {
    @TempDir Path temp;
    static final OwnerRef A=new OwnerRef("user","a"),B=new OwnerRef("user","b"),C=new OwnerRef("org","b");
    static final Money PRICE=new Money("CNY",10000,2);
    static final Instant T=Instant.EPOCH;
    Path refDb(){return temp.resolve("ref.db");}
    SqliteRechargeRepository recharge(){return new SqliteRechargeRepository(temp.resolve("recharge.db"));}
    SqliteReferralRepository referral(){return new SqliteReferralRepository(refDb());}
    Clock clock(long n){return Clock.fixed(T.plusSeconds(n),ZoneOffset.UTC);}
    AccountService accounts(){return new AccountService(new SqliteGrantStore(temp.resolve("core.db")),clock(0));}
    RechargeService orders(){return new RechargeService(recharge(),"CNY",2,Duration.ofMinutes(30),clock(0),accounts(),
            new RechargeAuthorization(){
                public boolean managePackage(String caller,String id){return true;}
                public boolean order(String caller,String id,OwnerRef owner,String account,OrderAction action){return true;}
            });}
    void setup(){orders().createPackage("ops","p","p",PRICE,new Quantity(1000,0));}
    void order(String id,OwnerRef owner,String account){
        accounts().open(new AccountLifecycle.Open("fixture","open-"+account,account,owner,0,new SourceRef("test","fixture","recharge")));
        orders().createOrder("user",id,id,"p",owner,account);
    }
    PaymentReceipt pay(String id,String order,long at,Money amount){
        return new RechargePaymentService(recharge(),clock(100),"trusted"::equals)
                .confirm("trusted","m-"+id,new PaymentFact(id,order,amount,T.plusSeconds(at)));
    }
    ReferralRegistrationService registrations(){return new ReferralRegistrationService(referral(),clock(100),"trusted"::equals);}
    RegistrationFact reg(String id,OwnerRef owner,OwnerRef inviter,long at){
        var f=new RegistrationFact(id,owner,"reward-"+id,2,T.plusSeconds(at),inviter);
        registrations().confirm("trusted","m-"+id,f);
        return f;
    }
    FirstRechargeQualificationService service(){return new FirstRechargeQualificationService(referral(),recharge());}
    void refund(String payment,long at){
        var r=new RechargeRefundService(recharge(),clock(100),"trusted"::equals,identity->{})
                .confirm("trusted","refund-"+payment,new RefundFact("r-"+payment,payment,PRICE,T.plusSeconds(at)));
        assertEquals(RefundReceipt.Outcome.MATCHED,r.outcome());
    }
    @Test void realFirstPaymentUsesOriginalRoleAccountsAndTriggerTime(){
        setup();var a=reg("a",A,null,1);var b=reg("b",B,A,10);
        order("o",B,"purchase-b");
        var p=pay("b","o",10,PRICE);assertTrue(p.first());
        var result=service().qualify("b");
        assertEquals(QUALIFIED,result.outcome());
        var q=result.qualification();
        assertEquals(p.fact(),q.payment());
        assertEquals(a,q.inviterFact().beneficiary());
        assertEquals(b,q.inviteeFact().beneficiary());
        assertEquals(T.plusSeconds(10),q.inviterFact().occurredAt());
        assertEquals("referral.first-recharge",q.inviterFact().factDomain());
        assertEquals("INVITER:b",q.inviterFact().factId());
        assertEquals("INVITEE:b",q.inviteeFact().factId());
        assertEquals(result,service().find("b").orElseThrow());
        assertEquals(result,service().qualify("b"));
        var registered=new RegistrationQualificationService(referral()).qualify("b").orElseThrow();
        assertNotEquals(registered.inviterFact().factDomain(),q.inviterFact().factDomain());
        assertEquals(new Quantity(0,0),new GrantService(new SqliteGrantStore(temp.resolve("core.db")),clock(100)).balance("purchase-b"));
    }
    @Test void differentAccountSecondPaymentNeverQualifies(){
        setup();reg("a",A,null,1);reg("b",B,A,2);
        order("o1",B,"one");order("o2",B,"two");
        assertTrue(pay("first","o1",20,PRICE).first());
        assertFalse(pay("second","o2",10,PRICE).first());
        assertEquals(NOT_FIRST,service().qualify("second").outcome());
        assertTrue(service().find("second").isEmpty());
        assertEquals(QUALIFIED,service().qualify("first").outcome());
    }
    @Test void paymentUnknownOrAbnormalDoesNotCreateQualification(){
        setup();reg("a",A,null,1);reg("b",B,A,2);order("o",B,"one");
        assertEquals("PAYMENT_NOT_FOUND",assertThrows(ReferralException.class,()->service().qualify("missing")).code());
        assertEquals(PaymentReceipt.Outcome.AMOUNT_MISMATCH,pay("bad","o",10,new Money("CNY",9999,2)).outcome());
        assertEquals(NOT_ACCEPTED,service().qualify("bad").outcome());
        assertTrue(service().find("bad").isEmpty());
        assertEquals(QUALIFIED,service().qualify(pay("good","o",11,PRICE).fact().paymentId()).outcome());
    }
    @Test void sameIdDifferentOwnerCannotUseAnotherRegistration(){
        setup();reg("a",A,null,1);reg("b",B,A,2);
        order("o",C,"org-account");pay("p","o",10,PRICE);
        assertEquals(WAIT_REGISTRATION,service().qualify("p").outcome());
        assertEquals(WAIT_REGISTRATION,service().find("p").orElseThrow().outcome());
        reg("org",C,null,3);
        assertEquals(NO_INVITATION,service().qualify("p").outcome());
    }
    @Test void earlyPaymentWaitsForOriginalRegistrationAndExplicitProof(){
        setup();order("o",B,"one");pay("p","o",10,PRICE);
        assertEquals(WAIT_REGISTRATION,service().qualify("p").outcome());
        reg("b",B,A,5);
        assertEquals(WAIT_INVITER,service().qualify("p").outcome());
        reg("a",A,null,1);
        assertEquals(WAIT_INVITER,service().qualify("p").outcome());
        registrations().resolve("b");
        assertEquals(WAIT_INVITER,service().find("p").orElseThrow().outcome());
        assertEquals(QUALIFIED,service().qualify("p").outcome());
        assertEquals(T.plusSeconds(10),service().find("p").orElseThrow().qualification().payment().occurredAt());
    }
    @Test void paymentEarlierThanRegistrationIsNotReplacedBySecond(){
        setup();order("o",B,"one");order("o2",B,"two");
        pay("p","o",5,PRICE);reg("a",A,null,1);reg("b",B,A,6);
        assertEquals(BEFORE_REGISTRATION,service().qualify("p").outcome());
        pay("p2","o2",10,PRICE);
        assertEquals(NOT_FIRST,service().qualify("p2").outcome());
    }
    @Test void matchedRefundBlocksNewPositivePreservesHistoricalQualification(){
        setup();reg("a",A,null,1);reg("b",B,A,2);order("o",B,"one");order("o2",B,"two");
        pay("p","o",10,PRICE);
        var old=service().qualify("p");assertEquals(QUALIFIED,old.outcome());
        refund("p",20);
        assertEquals(REFUNDED,service().qualify("p").outcome());
        assertNull(service().qualify("p").qualification());
        assertEquals(old,service().find("p").orElseThrow());
        pay("p2","o2",30,PRICE);
        assertEquals(NOT_FIRST,service().qualify("p2").outcome());
        assertTrue(new RegistrationQualificationService(referral()).qualify("b").isPresent());
    }
    @Test void refundBeforeQualificationDoesNotCreatePositive(){
        setup();reg("a",A,null,1);reg("b",B,A,2);order("o",B,"one");pay("p","o",10,PRICE);
        refund("p",20);
        assertEquals(REFUNDED,service().qualify("p").outcome());
        assertTrue(service().find("p").isEmpty());
    }
    private void sql(String statement) throws Exception {
        try(var connection=java.sql.DriverManager.getConnection("jdbc:sqlite:"+refDb());
            var s=connection.createStatement()) {
            s.execute(statement);
        }
    }
    private long observationCount() throws Exception {
        try(var connection=java.sql.DriverManager.getConnection("jdbc:sqlite:"+refDb());
            var s=connection.createStatement();
            var rows=s.executeQuery("SELECT COUNT(*) FROM referral_first_recharge_observation")) {
            assertTrue(rows.next());
            return rows.getLong(1);
        }
    }
    private <T> java.util.List<T> race(java.util.concurrent.Callable<T> left,
                                       java.util.concurrent.Callable<T> right) throws Exception {
        var gate=new java.util.concurrent.CountDownLatch(1);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var one=pool.submit(()->{gate.await();return left.call();});
            var two=pool.submit(()->{gate.await();return right.call();});
            gate.countDown();
            return java.util.List.of(one.get(20,java.util.concurrent.TimeUnit.SECONDS),
                    two.get(20,java.util.concurrent.TimeUnit.SECONDS));
        }
    }
    @Test void failedInitialObservationAndPendingPromotionRollBackOnReopen() throws Exception {
        setup();order("o",B,"purchase");pay("p","o",10,PRICE);
        referral(); // Initialize the independent REF schema before installing the fault trigger.
        sql("CREATE TRIGGER fail_observation AFTER INSERT ON referral_first_recharge_observation BEGIN SELECT RAISE(ABORT,'injected'); END");
        assertEquals("REFERRAL_STORAGE_FAILURE",assertThrows(ReferralException.class,()->service().qualify("p")).code());
        assertTrue(service().find("p").isEmpty());
        assertTrue(recharge().read(tx->tx.paymentById("p").orElseThrow()).first());
        assertEquals(0,observationCount());
        sql("DROP TRIGGER fail_observation");
        assertEquals(WAIT_REGISTRATION,service().qualify("p").outcome());
        reg("b",B,A,5);reg("a",A,null,1);registrations().resolve("b");
        sql("CREATE TRIGGER fail_promotion AFTER UPDATE ON referral_first_recharge_observation BEGIN SELECT RAISE(ABORT,'injected'); END");
        assertEquals("REFERRAL_STORAGE_FAILURE",assertThrows(ReferralException.class,()->service().qualify("p")).code());
        assertEquals(WAIT_REGISTRATION,service().find("p").orElseThrow().outcome());
        assertEquals(1,observationCount());
        sql("DROP TRIGGER fail_promotion");
        var result=service().qualify("p");
        assertEquals(QUALIFIED,result.outcome());
        assertEquals(result,service().find("p").orElseThrow());
        assertEquals(1,observationCount());
    }
    @Test void failureAfterReferralWriteBeforeCommitRollsBackButPaymentRemains() throws Exception {
        setup();reg("a",A,null,1);reg("b",B,A,2);order("o",B,"purchase");pay("p","o",10,PRICE);
        var real=referral();
        RegistrationRepository failure=new RegistrationRepository() {
            public <T> T read(java.util.function.Function<Session,T> action){return real.read(action);}
            public <T> T write(java.util.function.Function<Session,T> action){
                return real.write(tx->{
                    action.apply(tx);
                    throw new ReferralException("INJECTED_AFTER_WRITE");
                });
            }
        };
        var failing=new FirstRechargeQualificationService(failure,recharge());
        assertEquals("INJECTED_AFTER_WRITE",assertThrows(ReferralException.class,()->failing.qualify("p")).code());
        assertEquals(0,observationCount());
        assertTrue(service().find("p").isEmpty());
        assertTrue(recharge().read(tx->tx.paymentById("p").orElseThrow()).first());
        assertEquals(QUALIFIED,service().qualify("p").outcome());
    }
    @Test void concurrentFirstPaymentAndQualificationAcrossOwnerAccounts() throws Exception {
        setup();reg("a",A,null,1);reg("b",B,A,2);order("o1",B,"purchase1");order("o2",B,"purchase2");
        var payments=race(()->pay("p1","o1",10,PRICE),()->pay("p2","o2",11,PRICE));
        assertEquals(1,payments.stream().filter(PaymentReceipt::first).count());
        var winner=payments.stream().filter(PaymentReceipt::first).findFirst().orElseThrow().fact().paymentId();
        var loser=payments.stream().filter(p->!p.first()).findFirst().orElseThrow().fact().paymentId();
        var qualified=race(()->service().qualify(winner),()->service().qualify(winner));
        assertEquals(QUALIFIED,qualified.getFirst().outcome());
        assertEquals(qualified.getFirst(),qualified.getLast());
        assertEquals(NOT_FIRST,service().qualify(loser).outcome());
        assertEquals(qualified.getFirst(),service().find(winner).orElseThrow());
        assertEquals(1,observationCount());
    }
    @Test void concurrentResolveAndQualifyConvergeUsingOriginalProof() throws Exception {
        setup();order("o",B,"purchase");pay("p","o",10,PRICE);reg("b",B,A,5);
        assertEquals(WAIT_INVITER,service().qualify("p").outcome());
        reg("a",A,null,1);
        var results=race(()->registrations().resolve("b").outcome().name(),()->service().qualify("p").outcome().name());
        assertEquals("BOUND",results.getFirst());
        assertTrue(java.util.Set.of("WAIT_INVITER","QUALIFIED").contains(results.getLast()));
        var stable=service().qualify("p");
        assertEquals(QUALIFIED,stable.outcome());
        assertEquals(stable,service().find("p").orElseThrow());
        assertEquals(1,observationCount());
    }
    @Test void earlyRefundBeforePaymentCanMatchAndBlocksNewQualification() {
        setup();reg("a",A,null,1);reg("b",B,A,2);order("o",B,"purchase");
        var refunds=new RechargeRefundService(recharge(),clock(100),"trusted"::equals,identity->{});
        var early=refunds.confirm("trusted","early",new RefundFact("early","p",PRICE,T.plusSeconds(20)));
        assertEquals(RefundReceipt.Outcome.WAITING_PAYMENT,early.outcome());
        assertTrue(pay("p","o",10,PRICE).first());
        assertEquals(RefundReceipt.Outcome.MATCHED,refunds.refund("early").outcome());
        assertEquals(REFUNDED,service().qualify("p").outcome());
        assertTrue(service().find("p").isEmpty());
        assertTrue(new RegistrationQualificationService(referral()).qualify("b").isPresent());
    }
    @Test void mismatchedRefundDoesNotBlockButMatchedFactSurvivesFenceFailure() {
        setup();reg("a",A,null,1);reg("b",B,A,2);order("o",B,"purchase");pay("p","o",10,PRICE);
        var refunds=new RechargeRefundService(recharge(),clock(100),"trusted"::equals,identity->{
            throw new IllegalStateException("fixture fence failure");
        });
        var partial=refunds.confirm("trusted","partial",new RefundFact("partial","p",new Money("CNY",1,2),T.plusSeconds(20)));
        assertEquals(RefundReceipt.Outcome.AMOUNT_MISMATCH,partial.outcome());
        var prior=service().qualify("p");
        assertEquals(QUALIFIED,prior.outcome());
        assertThrows(IllegalStateException.class,()->refunds.confirm("trusted","matched",
                new RefundFact("matched","p",PRICE,T.plusSeconds(21))));
        assertEquals(RefundReceipt.Outcome.MATCHED,refunds.refund("matched").outcome());
        boolean acknowledged=recharge().read(tx->tx.refundFenceAcknowledged("matched"));
        assertFalse(acknowledged);
        assertEquals(REFUNDED,service().qualify("p").outcome());
        assertEquals(prior,service().find("p").orElseThrow());
    }
    @Test void refundInSnapshotGapLeavesHistoryButNextQualificationIsBlocked() throws Exception {
        setup();reg("a",A,null,1);reg("b",B,A,2);order("o",B,"purchase");pay("p","o",10,PRICE);
        var real=referral();
        // Deterministically commit actual refund after the RCH read snapshot closed,
        // before the REF transaction starts. This is a history observation, not an authorization.
        RegistrationRepository boundary=new RegistrationRepository() {
            public <T> T read(java.util.function.Function<Session,T> action){return real.read(action);}
            public <T> T write(java.util.function.Function<Session,T> action){
                refund("p",20);
                return real.write(action);
            }
        };
        var historical=new FirstRechargeQualificationService(boundary,recharge()).qualify("p");
        assertEquals(QUALIFIED,historical.outcome());
        boolean matched=recharge().read(tx->tx.hasMatchedRefund("p"));
        assertTrue(matched);
        assertEquals(historical,service().find("p").orElseThrow());
        var current=service().qualify("p");
        assertEquals(REFUNDED,current.outcome());
        assertNull(current.qualification());
        assertEquals(1,observationCount());
    }
    @Test void oldReferralDatabaseAddsObservationTableWithoutImplicitQualification() throws Exception {
        setup();reg("a",A,null,1);reg("b",B,A,2);order("o",B,"purchase");pay("p","o",10,PRICE);
        var registration=new RegistrationQualificationService(referral()).qualify("b").orElseThrow();
        sql("DROP TABLE referral_first_recharge_observation");
        assertTrue(service().find("p").isEmpty());
        assertEquals(registration,new RegistrationQualificationService(referral()).find("b").orElseThrow());
        assertEquals(QUALIFIED,service().qualify("p").outcome());
    }
    @Test void invalidOriginalInviterNeverReplacedAfterFirstPayment() {
        setup();reg("b",B,B,2);order("o",B,"purchase");order("o2",B,"purchase2");pay("p","o",10,PRICE);
        assertEquals(INVALID_INVITATION,service().qualify("p").outcome());
        assertEquals(INVALID_INVITATION,service().find("p").orElseThrow().outcome());
        pay("p2","o2",20,PRICE);
        assertEquals(NOT_FIRST,service().qualify("p2").outcome());
    }
    @Test void exactMicrosAndOpaqueRoleIdentityRemainStableAcrossReopen() {
        setup();reg("a",A,null,1);
        var b=new RegistrationFact("INVITER:id",B,"reward-b",3,T.plusSeconds(2).plusNanos(123000),A);
        registrations().confirm("trusted","m-b",b);
        order("o",B,"purchase");
        var p=new PaymentFact("INVITEE:id","o",PRICE,T.plusSeconds(2).plusNanos(124000));
        new RechargePaymentService(recharge(),clock(100),"trusted"::equals).confirm("trusted","m-p",p);
        var q=service().qualify(p.paymentId()).qualification();
        assertEquals(p,q.payment());
        assertEquals(b,q.inviteeFact().beneficiary());
        assertEquals("INVITER:INVITEE:id",q.inviterFact().factId());
        assertEquals("INVITEE:INVITEE:id",q.inviteeFact().factId());
        assertEquals(p.occurredAt(),q.inviterFact().occurredAt());
        assertEquals(q,service().find(p.paymentId()).orElseThrow().qualification());
    }

}
