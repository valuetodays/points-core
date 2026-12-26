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
}
