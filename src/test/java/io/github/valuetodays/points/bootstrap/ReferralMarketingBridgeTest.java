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
import io.github.valuetodays.points.referral.application.*;
import io.github.valuetodays.points.referral.domain.*;
import io.github.valuetodays.points.referral.infrastructure.SqliteReferralRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.valuetodays.points.referral.domain.RegistrationQualification.Role.*;

class ReferralMarketingBridgeTest {
    @TempDir Path temp;
    private static final OwnerRef A=new OwnerRef("user","a"), B=new OwnerRef("user","b");
    private static final Instant T=Instant.EPOCH;
    private static final Money PRICE=new Money("CNY",10000,2);
    private Clock clock(long at){return Clock.fixed(T.plusSeconds(at),ZoneOffset.UTC);}
    private SqliteReferralRepository referral(){return new SqliteReferralRepository(temp.resolve("ref.db"));}
    private SqliteRechargeRepository recharge(){return new SqliteRechargeRepository(temp.resolve("rch.db"));}
    private AccountService accounts(){return new AccountService(new SqliteGrantStore(temp.resolve("core.db")),clock(0));}
    private GrantService core(){return new GrantService(new SqliteGrantStore(temp.resolve("core.db")),clock(100));}
    private void open(String id,OwnerRef owner,int scale){
        accounts().open(new AccountLifecycle.Open("fixture","open-"+id,id,owner,scale,new SourceRef("test","fixture",id)));
    }
    private void registration(boolean qualify){
        var s=new ReferralRegistrationService(referral(),clock(30),"trusted"::equals);
        s.confirm("trusted","a",new RegistrationFact("a",A,"reward-a",2,T.plusSeconds(1),null));
        s.confirm("trusted","b",new RegistrationFact("b",B,"reward-b",3,T.plusSeconds(5),A));
        if (qualify) {
            new RegistrationQualificationService(referral()).qualify("b").orElseThrow();
        }
    }
    private void paid(boolean qualify){
        open("purchase-b",B,0);
        var orders=new RechargeService(recharge(),"CNY",2,Duration.ofMinutes(30),clock(0),accounts(),new RechargeAuthorization(){
            public boolean managePackage(String caller,String id){return true;}
            public boolean order(String caller,String id,OwnerRef owner,String account,OrderAction action){return true;}
        });
        orders.createPackage("ops","p","p",PRICE,new Quantity(1000,0));
        orders.createOrder("app","o","o","p",B,"purchase-b");
        new RechargePaymentService(recharge(),clock(30),"trusted"::equals).confirm("trusted","m",
                new PaymentFact("b","o",PRICE,T.plusSeconds(10)));
        if (qualify) {
            assertNotNull(new FirstRechargeQualificationService(referral(),recharge()).qualify("b").qualification());
        }
    }
    private EventSourceAuthorization authorization(){
        return ReferralMarketingBridge.authorization(referral(),recharge(),accounts());
    }
    private PersistentRewardIntake intake(long at){
        return new PersistentRewardIntake(new BusinessEventValidator(authorization(),clock(at),
                List.of(ReferralMarketingBridge.REGISTRATION_SCHEMA,ReferralMarketingBridge.FIRST_RECHARGE_SCHEMA)),
                new SqliteRewardRepository(temp.resolve("marketing.db"),clock(at)));
    }
    private ReferralMarketingBridge bridge(long at){
        return new ReferralMarketingBridge(referral(),recharge(),accounts(),intake(at));
    }
    private static void error(String code,org.junit.jupiter.api.function.Executable call){
        assertEquals(code,assertThrows(ReferralException.class,call).code());
    }
    private static BusinessEvent event(RewardIntakeResult result){return result.qualification().receipt().event();}
    private static EventSubmission submission(BusinessEvent e){
        return new EventSubmission(e.message().eventId(),e.fact().domain(),e.fact().factId(),e.eventType(),
                e.schemaVersion(),e.occurredAt(),e.subjectId(),e.beneficiaryId(),e.accountId(),e.attributes());
    }
    @Test void twoRegistrationRoleFactsAreAcceptedIndependentlyWithoutGrant(){
        registration(true);open("reward-a",A,2);open("reward-b",B,3);
        var a=event(bridge(40).receiveRegistration("b",INVITER));
        var b=event(bridge(41).receiveRegistration("b",INVITEE));
        assertEquals(new BusinessEvent.FactIdentity("referral.registration","INVITER:b"),a.fact());
        assertEquals("INVITEE:b",b.fact().factId());
        assertEquals("reward-a",a.accountId());assertEquals("reward-b",b.accountId());
        assertEquals("4:user1:a",a.beneficiaryId());assertEquals("4:user1:b",b.beneficiaryId());
        assertEquals(T.plusSeconds(5),a.occurredAt());assertEquals(a.occurredAt(),b.occurredAt());
        assertEquals(Map.of("role","INVITER","registrationId","b","beneficiaryRegistrationId","a","pointScale",2L),a.attributes());
        assertEquals(a,event(bridge(50).receiveRegistration("b",INVITER)));
        assertEquals(new Quantity(0,2),core().balance("reward-a"));
        assertEquals(new Quantity(0,3),core().balance("reward-b"));
    }
    @Test void missingAccountDoesNotConsumeOtherRoleAndCanBeExplicitlyOpenedLater(){
        registration(true);open("reward-b",B,3);
        error("REFERRAL_ACCOUNT_NOT_FOUND",()->bridge(40).receiveRegistration("b",INVITER));
        var b=event(bridge(41).receiveRegistration("b",INVITEE));
        open("reward-a",A,2);
        var result=bridge(45).receiveRegistration("b",INVITER);
        assertEquals(T.plusSeconds(45),result.qualification().receipt().receivedAt());
        assertEquals(T.plusSeconds(5),event(result).occurredAt());
        assertEquals(b,event(bridge(50).receiveRegistration("b",INVITEE)));
    }
    @Test void originalAccountOwnerTypeAndScaleAreVerifiedWithoutSubstitutingAccount(){
        registration(true);open("reward-a",new OwnerRef("org","a"),2);open("reward-b",B,2);
        open("alternate-a",A,2);open("alternate-b",B,3);
        error("REFERRAL_ACCOUNT_OWNER_MISMATCH",()->bridge(40).receiveRegistration("b",INVITER));
        error("REFERRAL_ACCOUNT_SCALE_MISMATCH",()->bridge(40).receiveRegistration("b",INVITEE));
    }
    @Test void restrictedOrClosedAccountIdentityStillValidForIntake(){
        registration(true);open("reward-a",A,2);open("reward-b",B,3);
        accounts().transition(new AccountLifecycle.Transition("fixture","t-a","reward-a",AccountAction.RESTRICT,0,new SourceRef("test","fixture","a"),"test"));
        accounts().transition(new AccountLifecycle.Transition("fixture","t-b","reward-b",AccountAction.CLOSE,0,new SourceRef("test","fixture","b"),"test"));
        assertEquals("reward-a",event(bridge(40).receiveRegistration("b",INVITER)).accountId());
        assertEquals("reward-b",event(bridge(40).receiveRegistration("b",INVITEE)).accountId());
    }
    @Test void firstRechargeUsesOriginalAmountAndAccountsSeparateFromRegistration(){
        registration(true);open("reward-a",A,2);open("reward-b",B,3);paid(true);
        var a=event(bridge(40).receiveFirstRecharge("b",INVITER));
        var b=event(bridge(41).receiveFirstRecharge("b",INVITEE));
        assertEquals(new BusinessEvent.FactIdentity("referral.first-recharge","INVITER:b"),a.fact());
        assertEquals("reward-a",a.accountId());assertEquals("reward-b",b.accountId());
        assertEquals(T.plusSeconds(10),a.occurredAt()); assertEquals(a.occurredAt(),b.occurredAt());
        assertEquals(10000L,a.attributes().get("paid"));
        assertEquals("CNY",a.attributes().get("currency"));assertEquals(2L,a.attributes().get("scale"));
        assertEquals(true,a.attributes().get("first"));
        assertEquals(new PaidAmount("CNY",2,10000),ReferralMarketingBridge.FIRST_RECHARGE_BINDING.extract(a,ReferralMarketingBridge.FIRST_RECHARGE_SCHEMA));
        assertNotEquals(a.fact(),event(bridge(45).receiveRegistration("b",INVITER)).fact());
        assertEquals(a,event(bridge(50).receiveFirstRecharge("b",INVITER)));
        assertEquals(new Quantity(0,0),core().balance("purchase-b"));
    }
    @Test void noPersistedQualificationCannotBeMaterializedByBridge(){
        registration(false);open("reward-a",A,2);open("reward-b",B,3);paid(false);
        error("REFERRAL_QUALIFICATION_REQUIRED",()->bridge(40).receiveRegistration("b",INVITER));
        error("REFERRAL_QUALIFICATION_REQUIRED",()->bridge(40).receiveFirstRecharge("b",INVITEE));
        assertTrue(new RegistrationQualificationService(referral()).find("b").isEmpty());
        assertTrue(new FirstRechargeQualificationService(referral(),recharge()).find("b").isEmpty());
    }
    @Test void authorizationReconstructsCompleteEnvelopeRejectsChangedRoleAndOtherFields(){
        registration(true);open("reward-a",A,2);open("reward-b",B,3);paid(true);
        var e=submission(event(bridge(40).receiveFirstRecharge("b",INVITER)));
        var auth=authorization();
        assertTrue(auth.allowed("referral",e));assertFalse(auth.allowed("client",e));
        var attrs=new HashMap<>(e.attributes());attrs.put("paid",10001L);
        var changed=new EventSubmission(e.eventId(),e.factDomain(),e.factId(),e.eventType(),e.schemaVersion(),
                e.occurredAt(),e.subjectId(),e.beneficiaryId(),e.accountId(),attrs);
        assertFalse(auth.allowed("referral",changed));
        assertEquals("UNTRUSTED_EVENT",assertThrows(EventException.class,()->intake(41).receive("referral",changed,2)).code());
        assertFalse(auth.allowed("referral",new EventSubmission(e.eventId(),e.factDomain(),"INVITEE:b",
                e.eventType(),e.schemaVersion(),e.occurredAt(),e.subjectId(),e.beneficiaryId(),e.accountId(),e.attributes())));
        assertFalse(auth.allowed("referral",new EventSubmission(e.eventId(),e.factDomain(),e.factId(),e.eventType(),
                e.schemaVersion(),e.occurredAt().plusSeconds(1),e.subjectId(),e.beneficiaryId(),"purchase-b",e.attributes())));
    }
    @Test void matchedRefundBlocksNewFirstRechargeIntakeAndAuthorizationButNotRegistration(){
        registration(true);open("reward-a",A,2);open("reward-b",B,3);paid(true);
        var submitted=submission(event(bridge(40).receiveFirstRecharge("b",INVITER)));
        var refund=new RechargeRefundService(recharge(),clock(50),"trusted"::equals,ignored->{})
                .confirm("trusted","r",new RefundFact("r","b",PRICE,T.plusSeconds(20)));
        assertEquals(RefundReceipt.Outcome.MATCHED,refund.outcome());
        error("REFERRAL_PAYMENT_REFUNDED",()->bridge(51).receiveFirstRecharge("b",INVITEE));
        assertFalse(authorization().allowed("referral",submitted));
        assertEquals("reward-b",event(bridge(51).receiveRegistration("b",INVITEE)).accountId());
    }
}
