package io.github.valuetodays.points.bootstrap;

import io.github.valuetodays.points.application.*;
import io.github.valuetodays.points.application.port.StorageException;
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
import java.util.concurrent.*;
import java.sql.DriverManager;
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

    private void publish(String id,EventSchema schema,RegistrationQualification.Role role,int scale,
                         boolean proportional,long units,long budget,long end,long min,List<FrequencyPolicy> frequency) {
        var config=ReferralFirstRechargeScenarios.config(id,schema,role,scale,proportional,units,budget,T.plusSeconds(end),min,frequency);
        ReferralFirstRechargeScenarios.publish(temp.resolve("marketing.db"),clock(0),id,config);
    }
    private GrantReceipt fulfill(RewardIntakeResult result,String campaign,long at) {
        return new PersistentRewardFulfillment(new SqliteRewardRepository(temp.resolve("marketing.db"),clock(at)),
                new GrantService(new SqliteGrantStore(temp.resolve("core.db")),clock(at))).fulfill(event(result).fact(),campaign);
    }
    private void rewardAccounts(){
        registration(true);
        open("reward-a",A,2);
        open("reward-b",B,3);
    }
    @Test void realFourGrantsUseIndependentOriginalAccountsAndReceiptReplay(){
        var reg=ReferralMarketingBridge.REGISTRATION_SCHEMA;
        var first=ReferralMarketingBridge.FIRST_RECHARGE_SCHEMA;
        publish("ra",reg,INVITER,2,false,5000,5000,1000,0,List.of());
        publish("rb",reg,INVITEE,3,false,100000,100000,1000,0,List.of());
        publish("pa",first,INVITER,2,true,1,10000,1000,0,List.of());
        publish("pb",first,INVITEE,3,true,2,200000,1000,0,List.of());
        rewardAccounts();paid(true);
        var ra=bridge(40).receiveRegistration("b",INVITER);
        var rb=bridge(41).receiveRegistration("b",INVITEE);
        var pa=bridge(42).receiveFirstRecharge("b",INVITER);
        var pb=bridge(43).receiveFirstRecharge("b",INVITEE);
        assertEquals(new Quantity(0,2),core().balance("reward-a"));
        assertEquals(new Quantity(0,3),core().balance("reward-b"));
        var results=List.of(ra,rb,pa,pb);
        var campaigns=List.of("ra","rb","pa","pb");
        var amounts=List.of(new Quantity(5000,2),new Quantity(100000,3),new Quantity(10000,2),new Quantity(200000,3));
        var batches=new HashSet<String>();
        for (int i=0;i<results.size();i++) {
            var received=results.get(i);
            assertEquals(1,received.selections().size());
            var selected=received.selections().getFirst();
            assertEquals(RewardIntakeResult.State.PENDING,selected.state());
            assertEquals(campaigns.get(i),selected.plan().campaignId());
            assertEquals(amounts.get(i),selected.plan().item().quantity());
            var granted=fulfill(received,campaigns.get(i),50+i);
            assertEquals(PersistentRewardFulfillment.requestFor(selected.plan()),granted.request());
            assertEquals(event(received).occurredAt().plus(Duration.ofDays(30)),granted.windows().getFirst().intent().expiresAt());
            assertTrue(batches.add(granted.batches().getFirst().id()));
            assertEquals(granted,fulfill(received,campaigns.get(i),60+i));
        }
        assertEquals(new Quantity(15000,2),core().balance("reward-a"));
        assertEquals(new Quantity(300000,3),core().balance("reward-b"));
        assertEquals(new Quantity(0,0),core().balance("purchase-b"));
        assertEquals(2,core().assets("reward-a").size());
        assertEquals(2,core().assets("reward-b").size());
        var replay=bridge(1001).receiveFirstRecharge("b",INVITER);
        assertEquals(pa.selections().getFirst().plan(),replay.selections().getFirst().plan());
        assertEquals(RewardIntakeResult.State.SUCCEEDED,replay.selections().getFirst().state());
        assertEquals(pa.qualification().receipt(),replay.qualification().receipt());
    }
    @Test void insufficientBudgetForOneRoleDoesNotBlockOtherRole(){
        var reg=ReferralMarketingBridge.REGISTRATION_SCHEMA;
        publish("ra",reg,INVITER,2,false,5000,4999,1000,0,List.of());
        publish("rb",reg,INVITEE,3,false,100000,100000,1000,0,List.of());
        rewardAccounts();
        var a=bridge(40).receiveRegistration("b",INVITER);
        var b=bridge(41).receiveRegistration("b",INVITEE);
        assertEquals(RewardIntakeResult.State.BUDGET_INSUFFICIENT,a.selections().getFirst().state());
        assertEquals(RewardIntakeResult.State.PENDING,b.selections().getFirst().state());
        fulfill(b,"rb",50);
        assertEquals(RewardIntakeResult.State.BUDGET_INSUFFICIENT,bridge(51).receiveRegistration("b",INVITER).selections().getFirst().state());
        assertEquals(new Quantity(0,2),core().balance("reward-a"));
        assertEquals(new Quantity(100000,3),core().balance("reward-b"));
    }
    @Test void repeatInvitationsRespectBeneficiaryFrequencyNotEachRelationship(){
        var reg=ReferralMarketingBridge.REGISTRATION_SCHEMA;
        publish("ra",reg,INVITER,2,false,5000,50000,1000,0,List.of(new FrequencyPolicy(FrequencyPolicy.Period.ONCE,1,"UTC")));
        publish("rb",reg,INVITEE,3,false,100000,500000,1000,0,List.of(new FrequencyPolicy(FrequencyPolicy.Period.ONCE,1,"UTC")));
        rewardAccounts();
        var c=new OwnerRef("user","c");
        open("reward-c",c,3);
        new ReferralRegistrationService(referral(),clock(35),"trusted"::equals)
                .confirm("trusted","c",new RegistrationFact("c",c,"reward-c",3,T.plusSeconds(7),A));
        new RegistrationQualificationService(referral()).qualify("c").orElseThrow();
        var first=bridge(40).receiveRegistration("b",INVITER);
        var second=bridge(41).receiveRegistration("c",INVITER);
        assertNotEquals(event(first).fact(),event(second).fact());
        assertEquals(event(first).beneficiaryId(),event(second).beneficiaryId());
        assertTrue(second.selections().isEmpty());
        fulfill(first,"ra",50);
        fulfill(bridge(51).receiveRegistration("b",INVITEE),"rb",52);
        fulfill(bridge(53).receiveRegistration("c",INVITEE),"rb",54);
        assertEquals(new Quantity(5000,2),core().balance("reward-a"));
        assertEquals(new Quantity(100000,3),core().balance("reward-b"));
        assertEquals(new Quantity(100000,3),core().balance("reward-c"));
    }
    @Test void thresholdAndLateReceiptCannotBeReplacedByLaterPaymentOrReplay(){
        var first=ReferralMarketingBridge.FIRST_RECHARGE_SCHEMA;
        publish("pa",first,INVITER,2,true,1,10000,1000,10001,List.of());
        publish("pb",first,INVITEE,3,true,2,200000,45,0,List.of());
        rewardAccounts();paid(true);
        var a=bridge(45).receiveFirstRecharge("b",INVITER);
        var b=bridge(45).receiveFirstRecharge("b",INVITEE);
        assertTrue(a.selections().isEmpty());
        assertTrue(b.selections().isEmpty());
        assertTrue(b.qualification().decisions().stream().anyMatch(d->d.campaignId().equals("pb") &&
                d.outcome()==QualificationDecision.Outcome.RECEIPT_NOT_ACTIVE));
        assertTrue(bridge(46).receiveFirstRecharge("b",INVITER).selections().isEmpty());
        assertEquals(b.qualification().receipt(),bridge(46).receiveFirstRecharge("b",INVITEE).qualification().receipt());
        var orders=new RechargeService(recharge(),"CNY",2,Duration.ofMinutes(30),clock(0),accounts(),new RechargeAuthorization(){
            public boolean managePackage(String caller,String id){return true;}
            public boolean order(String caller,String id,OwnerRef owner,String account,OrderAction action){return true;}
        });
        orders.createPackage("ops","p2","p2",new Money("CNY",20000,2),new Quantity(2000,0));
        orders.createOrder("app","o2","o2","p2",B,"purchase-b");
        var later=new RechargePaymentService(recharge(),clock(60),"trusted"::equals).confirm("trusted","m2",
                new PaymentFact("later","o2",new Money("CNY",20000,2),T.plusSeconds(20)));
        assertFalse(later.first());
        assertNull(new FirstRechargeQualificationService(referral(),recharge()).qualify("later").qualification());
        error("REFERRAL_QUALIFICATION_REQUIRED",()->bridge(61).receiveFirstRecharge("later",INVITER));
        assertEquals(new Quantity(0,2),core().balance("reward-a"));
        assertEquals(new Quantity(0,3),core().balance("reward-b"));
    }
    @Test void registrationCampaignCannotUseFirstPaymentProportionalBinding(){
        var invalid=ReferralFirstRechargeScenarios.config("invalid",ReferralMarketingBridge.REGISTRATION_SCHEMA,
                INVITER,2,true,1,10000,T.plusSeconds(1000),0,List.of());
        var admin=ReferralFirstRechargeScenarios.admin(temp.resolve("marketing.db"),clock(0));
        admin.createDraft("invalid",invalid,"ops","draft");
        assertFalse(admin.preview("invalid",1,"ops").valid());
        assertThrows(CampaignException.class,()->admin.publish("invalid",1,"ops","publish"));
    }

    @Test void firstPaymentCanUseFixedRewardAndNewCampaignNeverReplansOriginalFact(){
        var first=ReferralMarketingBridge.FIRST_RECHARGE_SCHEMA;
        publish("fixed",first,INVITER,2,false,1234,1234,1000,0,List.of());
        rewardAccounts();paid(true);
        var a=bridge(40).receiveFirstRecharge("b",INVITER);
        var b=bridge(41).receiveFirstRecharge("b",INVITEE);
        assertEquals(new Quantity(1234,2),a.selections().getFirst().plan().item().quantity());
        assertTrue(b.selections().isEmpty());
        var receipt=fulfill(a,"fixed",50);
        var config=ReferralFirstRechargeScenarios.config("new",first,INVITEE,3,false,999,999,
                T.plusSeconds(1000),0,List.of());
        ReferralFirstRechargeScenarios.publish(temp.resolve("marketing.db"),clock(55),"new",config);
        assertTrue(bridge(60).receiveFirstRecharge("b",INVITEE).selections().isEmpty());
        assertEquals(a.selections().getFirst().plan(),bridge(60).receiveFirstRecharge("b",INVITER).selections().getFirst().plan());
        assertEquals(receipt,fulfill(a,"fixed",61));
        assertEquals(new Quantity(1234,2),core().balance("reward-a"));
        assertEquals(new Quantity(0,3),core().balance("reward-b"));
    }

    private void firstRewardFixture(){
        var schema=ReferralMarketingBridge.FIRST_RECHARGE_SCHEMA;
        publish("pa",schema,INVITER,2,true,1,10000,1000,0,List.of());
        publish("pb",schema,INVITEE,3,true,2,200000,1000,0,List.of());
        rewardAccounts();
        paid(true);
    }
    private SqliteRewardRepository rewards(long at){
        return new SqliteRewardRepository(temp.resolve("marketing.db"),clock(at));
    }
    private PersistentRewardFulfillment fulfillment(long at){
        return new PersistentRewardFulfillment(rewards(at),new GrantService(new SqliteGrantStore(temp.resolve("core.db")),clock(at)));
    }
    private GrantReceipt recover(RewardIntakeResult result,String campaign,long at){
        return fulfillment(at).recover(event(result).fact(),campaign);
    }
    private RewardCorrectionRepository.AuditSnapshot audit(RewardIntakeResult result,String campaign){
        return rewards(100).auditSnapshot(event(result).fact(),campaign);
    }
    private Optional<GrantReceipt> actualGrant(RewardIntakeResult result){
        var request=PersistentRewardFulfillment.requestFor(result.selections().getFirst().plan());
        return core().findGrant(request.caller(),request.requestId());
    }
    private void sql(String db,String statement) throws Exception {
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+temp.resolve(db));var st=c.createStatement()) {
            st.executeUpdate(statement);
        }
    }
    private void transition(String id,AccountAction action,long revision){
        accounts().transition(new AccountLifecycle.Transition("fixture","transition-"+id+"-"+revision,id,action,
                revision,new SourceRef("test","fixture",id),"scenario"));
    }
    @Test void restrictedInviterRecoversOriginalRequestWithoutRegrantingInvitee(){
        firstRewardFixture();
        var a=bridge(40).receiveFirstRecharge("b",INVITER);
        var b=bridge(41).receiveFirstRecharge("b",INVITEE);
        transition("reward-a",AccountAction.RESTRICT,0);
        assertEquals("ACCOUNT_RESTRICTED",assertThrows(DomainException.class,()->fulfill(a,"pa",50)).code());
        assertEquals(RewardIntakeResult.State.UNKNOWN,audit(a,"pa").selection().state());
        assertNull(audit(a,"pa").completion());
        assertTrue(actualGrant(a).isEmpty());
        assertEquals(10000,rewards(51).campaignRewardSummary("pa").occupiedUnits());
        var grantedB=fulfill(b,"pb",52);
        assertEquals("REWARD_OUTCOME_UNKNOWN",assertThrows(EventException.class,()->fulfill(a,"pa",53)).code());
        transition("reward-a",AccountAction.RESTORE,1);
        var grantedA=recover(a,"pa",54);
        assertEquals(PersistentRewardFulfillment.requestFor(a.selections().getFirst().plan()),grantedA.request());
        assertEquals(grantedA,recover(a,"pa",55));
        assertEquals(grantedB,recover(b,"pb",56));
        assertEquals(new Quantity(10000,2),core().balance("reward-a"));
        assertEquals(new Quantity(200000,3),core().balance("reward-b"));
    }
    @Test void closedRewardTargetNeverRedirectsToAnotherAccountOfSameOwner(){
        firstRewardFixture();
        open("alternate-a",A,2);
        var a=bridge(40).receiveFirstRecharge("b",INVITER);
        var b=bridge(41).receiveFirstRecharge("b",INVITEE);
        transition("reward-a",AccountAction.CLOSE,0);
        assertEquals("ACCOUNT_CLOSED",assertThrows(DomainException.class,()->fulfill(a,"pa",50)).code());
        var grantedB=fulfill(b,"pb",51);
        assertEquals("ACCOUNT_CLOSED",assertThrows(DomainException.class,()->recover(a,"pa",52)).code());
        assertEquals(RewardIntakeResult.State.UNKNOWN,audit(a,"pa").selection().state());
        assertEquals("reward-a",audit(a,"pa").selection().plan().accountId());
        assertTrue(actualGrant(a).isEmpty());
        assertEquals(new Quantity(0,2),core().balance("alternate-a"));
        assertEquals(grantedB,recover(b,"pb",53));
    }
    @Test void roleSpecificMarketingIntakeFailureRollsBackReceiptAndCanReceiveAgain() throws Exception {
        firstRewardFixture();
        rewards(40);
        sql("marketing.db","CREATE TRIGGER fail_referral_selection BEFORE INSERT ON marketing_reward_selection "+
                "WHEN NEW.domain='referral.first-recharge' AND NEW.fact_id='INVITER:b' "+
                "BEGIN SELECT RAISE(ABORT,'referral test'); END");
        assertEquals("EVENT_STORAGE_FAILURE",assertThrows(EventException.class,()->bridge(40).receiveFirstRecharge("b",INVITER)).code());
        var fact=new BusinessEvent.FactIdentity("referral.first-recharge","INVITER:b");
        var missing=rewards(41).auditFact(fact);
        assertNull(missing.original());
        assertFalse(missing.planFrozen());
        assertEquals(0,rewards(41).campaignRewardSummary("pa").occupiedUnits());
        var b=bridge(42).receiveFirstRecharge("b",INVITEE);
        var grantedB=fulfill(b,"pb",43);
        sql("marketing.db","DROP TRIGGER fail_referral_selection");
        var a=bridge(45).receiveFirstRecharge("b",INVITER);
        assertEquals(EventReceiptResult.Disposition.RECEIVED,a.qualification().disposition());
        assertEquals(T.plusSeconds(45),a.qualification().receipt().receivedAt());
        assertEquals(T.plusSeconds(10),event(a).occurredAt());
        fulfill(a,"pa",46);
        assertEquals(grantedB,recover(b,"pb",47));
        assertEquals(1,core().assets("reward-a").size());
        assertEquals(1,core().assets("reward-b").size());
    }
    @Test void realCoreBatchWriteFailureRollsBackHeaderAndOtherRoleStillGrants() throws Exception {
        firstRewardFixture();
        var a=bridge(40).receiveFirstRecharge("b",INVITER);
        var b=bridge(41).receiveFirstRecharge("b",INVITEE);
        sql("core.db","CREATE TRIGGER fail_referral_batch BEFORE INSERT ON grant_batch "+
                "WHEN NEW.account_id='reward-a' BEGIN SELECT RAISE(ABORT,'referral test'); END");
        assertThrows(StorageException.class,()->fulfill(a,"pa",50));
        assertTrue(actualGrant(a).isEmpty());
        assertTrue(core().assets("reward-a").isEmpty());
        assertEquals(RewardIntakeResult.State.UNKNOWN,audit(a,"pa").selection().state());
        assertNull(audit(a,"pa").completion());
        assertEquals(10000,rewards(51).campaignRewardSummary("pa").occupiedUnits());
        var grantedB=fulfill(b,"pb",52);
        sql("core.db","DROP TRIGGER fail_referral_batch");
        var grantedA=recover(a,"pa",53);
        assertEquals(grantedA,actualGrant(a).orElseThrow());
        assertEquals(grantedB,recover(b,"pb",54));
        assertEquals(1,core().assets("reward-a").size());
        assertEquals(1,core().assets("reward-b").size());
    }
    @Test void lostMarketingCompletionAfterRealCoreCommitRecoversOriginalReceipt() throws Exception {
        firstRewardFixture();
        var a=bridge(40).receiveFirstRecharge("b",INVITER);
        var b=bridge(41).receiveFirstRecharge("b",INVITEE);
        sql("marketing.db","CREATE TRIGGER fail_referral_completion BEFORE INSERT ON marketing_reward_completion "+
                "WHEN NEW.fact_id='INVITER:b' BEGIN SELECT RAISE(ABORT,'referral test'); END");
        assertEquals("EVENT_STORAGE_FAILURE",assertThrows(EventException.class,()->fulfill(a,"pa",50)).code());
        var original=actualGrant(a).orElseThrow();
        assertEquals(new Quantity(10000,2),core().balance("reward-a"));
        assertEquals(RewardIntakeResult.State.UNKNOWN,audit(a,"pa").selection().state());
        assertNull(audit(a,"pa").completion());
        var budget=rewards(51).campaignRewardSummary("pa");
        assertEquals(10000,budget.occupiedUnits());
        assertEquals(0,budget.succeededUnits());
        var grantedB=fulfill(b,"pb",52);
        sql("marketing.db","DROP TRIGGER fail_referral_completion");
        assertEquals(original,recover(a,"pa",53));
        assertEquals(original.id(),audit(a,"pa").completion().grantId());
        assertEquals(original.batches().getFirst().id(),audit(a,"pa").completion().batchId());
        assertEquals(10000,rewards(54).campaignRewardSummary("pa").succeededUnits());
        assertEquals(grantedB,recover(b,"pb",55));
        assertEquals(1,core().assets("reward-a").size());
        assertEquals(1,core().assets("reward-b").size());
    }
    @Test void failureAfterCompletionInsertRollsBackLinkAndConcurrentRecoveryUsesOneReceipt() throws Exception {
        firstRewardFixture();
        var a=bridge(40).receiveFirstRecharge("b",INVITER);
        var b=bridge(41).receiveFirstRecharge("b",INVITEE);
        sql("marketing.db","CREATE TRIGGER fail_referral_success BEFORE UPDATE ON marketing_reward_selection "+
                "WHEN NEW.fact_id='INVITER:b' AND NEW.state='SUCCEEDED' BEGIN SELECT RAISE(ABORT,'referral test'); END");
        assertEquals("EVENT_STORAGE_FAILURE",assertThrows(EventException.class,()->fulfill(a,"pa",50)).code());
        var original=actualGrant(a).orElseThrow();
        var unknown=audit(a,"pa");
        assertEquals(RewardIntakeResult.State.UNKNOWN,unknown.selection().state());
        assertNull(unknown.completion());
        var grantedB=fulfill(b,"pb",51);
        sql("marketing.db","DROP TRIGGER fail_referral_success");
        var start=new CountDownLatch(1);
        try (var pool=Executors.newFixedThreadPool(2)) {
            var one=pool.submit(()->{start.await();return recover(a,"pa",52);});
            var two=pool.submit(()->{start.await();return recover(a,"pa",53);});
            start.countDown();
            assertEquals(original,one.get(15,TimeUnit.SECONDS));
            assertEquals(original,two.get(15,TimeUnit.SECONDS));
        }
        assertEquals(RewardIntakeResult.State.SUCCEEDED,audit(a,"pa").selection().state());
        assertEquals(original.id(),audit(a,"pa").completion().grantId());
        assertEquals(grantedB,recover(b,"pb",54));
        assertEquals(1,core().assets("reward-a").size());
        assertEquals(1,core().assets("reward-b").size());
    }
    private GrantReceipt competingGrant(RewardIntakeResult result,String campaign,long at){
        try {
            return fulfill(result,campaign,at);
        } catch (EventException ex) {
            assertEquals("REWARD_OUTCOME_UNKNOWN",ex.code());
            return null;
        }
    }
    @Test void concurrentRoleReceiptsAndClaimsRemainIndependentAndIdempotent() throws Exception {
        firstRewardFixture();
        // Initialize the schema before the race; each operation reopens all actual stores.
        rewards(39);
        var start=new CountDownLatch(1);
        RewardIntakeResult a,b;
        try (var pool=Executors.newFixedThreadPool(4)) {
            var a1=pool.submit(()->{start.await();return bridge(40).receiveFirstRecharge("b",INVITER);});
            var a2=pool.submit(()->{start.await();return bridge(41).receiveFirstRecharge("b",INVITER);});
            var b1=pool.submit(()->{start.await();return bridge(42).receiveFirstRecharge("b",INVITEE);});
            var b2=pool.submit(()->{start.await();return bridge(43).receiveFirstRecharge("b",INVITEE);});
            start.countDown();
            a=a1.get(15,TimeUnit.SECONDS);
            b=b1.get(15,TimeUnit.SECONDS);
            var aReplay=a2.get(15,TimeUnit.SECONDS);
            var bReplay=b2.get(15,TimeUnit.SECONDS);
            assertEquals(a.qualification().receipt(),aReplay.qualification().receipt());
            assertEquals(a.selections(),aReplay.selections());
            assertEquals(b.qualification().receipt(),bReplay.qualification().receipt());
            assertEquals(b.selections(),bReplay.selections());
        }
        assertEquals(10000,rewards(44).campaignRewardSummary("pa").occupiedUnits());
        assertEquals(200000,rewards(44).campaignRewardSummary("pb").occupiedUnits());
        var launch=new CountDownLatch(1);
        List<GrantReceipt> attempts;
        try (var pool=Executors.newFixedThreadPool(4)) {
            var a1=pool.submit(()->{launch.await();return competingGrant(a,"pa",50);});
            var a2=pool.submit(()->{launch.await();return competingGrant(a,"pa",51);});
            var b1=pool.submit(()->{launch.await();return competingGrant(b,"pb",52);});
            var b2=pool.submit(()->{launch.await();return competingGrant(b,"pb",53);});
            launch.countDown();
            attempts=Arrays.asList(a1.get(15,TimeUnit.SECONDS),a2.get(15,TimeUnit.SECONDS),
                    b1.get(15,TimeUnit.SECONDS),b2.get(15,TimeUnit.SECONDS));
        }
        assertTrue(attempts.get(0)!=null || attempts.get(1)!=null);
        assertTrue(attempts.get(2)!=null || attempts.get(3)!=null);
        var ga=recover(a,"pa",54);
        var gb=recover(b,"pb",55);
        for (int i=0;i<attempts.size();i++) {
            if (attempts.get(i)!=null) {
                assertEquals(i<2?ga:gb,attempts.get(i));
            }
        }
        assertNotEquals(ga.id(),gb.id());
        assertEquals(new Quantity(10000,2),core().balance("reward-a"));
        assertEquals(new Quantity(200000,3),core().balance("reward-b"));
        assertEquals(1,core().assets("reward-a").size());
        assertEquals(1,core().assets("reward-b").size());
    }
    private CampaignConfig exclusiveConfig(String id,long units,int priority){
        var schema=ReferralMarketingBridge.REGISTRATION_SCHEMA;
        return new CampaignConfig(schema.eventType(),units,2,T,T.plusSeconds(1000),schema,
                new Condition.Comparison("role",Condition.Operator.EQ,List.of(INVITER.name())),List.of(),null,null,
                new RewardSettings("gift",new SourceRef("marketing","campaign",id),UsageScope.ANY,null,Duration.ofDays(30),
                        "referral-registration",priority),50000L);
    }
    @Test void exclusiveWinnerAndOriginalRevisionStayFrozenAfterNewPublication(){
        var db=temp.resolve("marketing.db");
        ReferralFirstRechargeScenarios.publish(db,clock(0),"winner",exclusiveConfig("winner",5000,10));
        ReferralFirstRechargeScenarios.publish(db,clock(0),"other",exclusiveConfig("other",10000,1));
        rewardAccounts();
        var original=bridge(40).receiveRegistration("b",INVITER);
        assertEquals(1,original.selections().size());
        var plan=original.selections().getFirst().plan();
        assertEquals("winner",plan.campaignId());
        assertEquals(1,plan.revision());
        assertEquals(new Quantity(5000,2),plan.item().quantity());
        var admin=ReferralFirstRechargeScenarios.admin(db,clock(50));
        admin.saveDraft("winner",exclusiveConfig("winner",20000,0),2,"ops","revision");
        admin.publish("winner",3,"ops","publish");
        var replay=bridge(51).receiveRegistration("b",INVITER);
        assertEquals(original.selections(),replay.selections());
        var receipt=fulfill(replay,"winner",52);
        assertEquals(PersistentRewardFulfillment.requestFor(plan),receipt.request());
        assertEquals(new Quantity(5000,2),core().balance("reward-a"));
        assertEquals(0,rewards(53).campaignRewardSummary("other").occupiedUnits());
        assertTrue(bridge(54).receiveRegistration("b",INVITEE).selections().isEmpty());
    }

    @Test void missingOriginalRewardAccountCanBeOpenedAndReceiveOriginalFirstPaymentReward(){
        var schema=ReferralMarketingBridge.FIRST_RECHARGE_SCHEMA;
        publish("pa",schema,INVITER,2,true,1,10000,1000,0,List.of());
        publish("pb",schema,INVITEE,3,true,2,200000,1000,0,List.of());
        registration(true);
        open("alternate-a",A,2);
        open("reward-b",B,3);
        paid(true);
        error("REFERRAL_ACCOUNT_NOT_FOUND",()->bridge(40).receiveFirstRecharge("b",INVITER));
        var b=bridge(41).receiveFirstRecharge("b",INVITEE);
        var grantedB=fulfill(b,"pb",42);
        open("reward-a",A,2);
        var a=bridge(45).receiveFirstRecharge("b",INVITER);
        assertEquals(T.plusSeconds(10),event(a).occurredAt());
        assertEquals(T.plusSeconds(45),a.qualification().receipt().receivedAt());
        var grantedA=fulfill(a,"pa",46);
        assertEquals("reward-a",grantedA.accountId());
        assertEquals(T.plusSeconds(10).plus(Duration.ofDays(30)),grantedA.windows().getFirst().intent().expiresAt());
        assertEquals(new Quantity(10000,2),core().balance("reward-a"));
        assertEquals(new Quantity(0,2),core().balance("alternate-a"));
        assertEquals(grantedB,recover(b,"pb",47));
    }
    private void incompatiblePaymentPolicy(String currency,int paymentScale,String code){
        var schema=ReferralMarketingBridge.FIRST_RECHARGE_SCHEMA;
        var config=new CampaignConfig(schema.eventType(),null,2,T,T.plusSeconds(1000),schema,
                new Condition.Comparison("role",Condition.Operator.EQ,List.of(INVITER.name())),List.of(),
                new RewardPolicy.Proportional(currency,paymentScale,2,1,1,0,null),ReferralMarketingBridge.FIRST_RECHARGE_BINDING,
                new RewardSettings("gift",new SourceRef("marketing","campaign","pa"),UsageScope.ANY,null,Duration.ofDays(30),null,0),10000L);
        ReferralFirstRechargeScenarios.publish(temp.resolve("marketing.db"),clock(0),"pa",config);
        publish("pb",schema,INVITEE,3,true,2,200000,1000,0,List.of());
        rewardAccounts();
        paid(true);
        assertEquals(code,assertThrows(EventException.class,()->bridge(40).receiveFirstRecharge("b",INVITER)).code());
        var fact=new BusinessEvent.FactIdentity("referral.first-recharge","INVITER:b");
        assertNull(rewards(41).auditFact(fact).original());
        assertEquals(0,rewards(41).campaignRewardSummary("pa").occupiedUnits());
        var b=bridge(42).receiveFirstRecharge("b",INVITEE);
        fulfill(b,"pb",43);
        assertEquals(new Quantity(0,2),core().balance("reward-a"));
        assertEquals(new Quantity(200000,3),core().balance("reward-b"));
    }
    @Test void incompatibleCurrencyRejectsOnlyAffectedRole(){
        incompatiblePaymentPolicy("USD",2,"PAYMENT_CURRENCY_MISMATCH");
    }
    @Test void incompatiblePaymentPrecisionRejectsOnlyAffectedRole(){
        incompatiblePaymentPolicy("CNY",3,"PAYMENT_SCALE_MISMATCH");
    }

    private ReferralRefundFence refundFence(long at){
        return new ReferralRefundFence(rewards(at));
    }
    private RechargeRefundService refunds(long at){
        return new RechargeRefundService(recharge(),clock(at),"trusted"::equals,refundFence(at));
    }
    private RefundFact refundFact(){
        return new RefundFact("r","b",PRICE,T.plusSeconds(20));
    }
    private boolean ack(){
        return recharge().read(tx->tx.refundFenceAcknowledged("r"));
    }
    private void assertFences(boolean payment,boolean inviter,boolean invitee){
        var status=refundFence(100).status("b");
        assertEquals(payment,status.payment());
        assertEquals(inviter,status.inviter());
        assertEquals(invitee,status.invitee());
        assertEquals(payment&&inviter&&invitee,status.complete());
    }
    private void blocked(RewardIntakeResult result,String campaign){
        assertEquals("REWARD_CORRECTED",assertThrows(EventException.class,()->fulfill(result,campaign,80)).code());
    }
    private RewardIntakeResult rechargeGift(){
        var schema=RechargeMarketingBridge.SCHEMA;
        var db=temp.resolve("marketing.db");
        var admin=new PersistentCampaignAdministration(new SqliteCampaignRepository(db),(s,i,a)->true,
                clock(0),Set.of(schema.eventType()),List.of(schema),List.of(RechargeMarketingBridge.BINDING));
        var settings=new RewardSettings("gift",new SourceRef("marketing","campaign","rch"),UsageScope.ANY,
                null,Duration.ofDays(30),null,0);
        admin.createDraft("rch",new CampaignConfig(schema.eventType(),200L,0,T,T.plusSeconds(1000),null,null,
                List.of(),null,null,settings,200L),"ops","draft");
        admin.publish("rch",1,"ops","publish");
        var intake=new PersistentRewardIntake(new BusinessEventValidator(RechargeMarketingBridge.authorization(recharge()),
                clock(40),List.of(schema)),rewards(40));
        return new RechargeMarketingBridge(recharge(),intake).receive("b");
    }
    @Test void refundFenceIdentityIsStableBeforeAnyReferralOrPaymentExists(){
        var facts=ReferralRefundFence.facts("x:INVITER:y");
        assertEquals(List.of(new BusinessEvent.FactIdentity("payments","x:INVITER:y"),
                new BusinessEvent.FactIdentity("referral.first-recharge","INVITER:x:INVITER:y"),
                new BusinessEvent.FactIdentity("referral.first-recharge","INVITEE:x:INVITER:y")),facts);
        assertThrows(ReferralException.class,()->refundFence(0).accept(new BusinessEvent.FactIdentity("referral.registration","x")));
        assertFalse(refundFence(0).status("x").complete());
    }
    @Test void matchedRefundFencesAllThreeFactsAndKeepsSuccessfulRoleAndRegistration(){
        firstRewardFixture();
        publish("ra",ReferralMarketingBridge.REGISTRATION_SCHEMA,INVITER,2,false,5000,5000,1000,0,List.of());
        var a=bridge(40).receiveFirstRecharge("b",INVITER);
        var b=bridge(41).receiveFirstRecharge("b",INVITEE);
        var g=rechargeGift();
        var original=fulfill(b,"pb",42);
        var reg=bridge(43).receiveRegistration("b",INVITER);
        var accepted=refunds(50).confirm("trusted","m",refundFact());
        assertEquals(RefundReceipt.Outcome.MATCHED,accepted.outcome());
        assertFences(true,true,true);
        assertTrue(ack());
        assertEquals(accepted,refunds(51).confirm("trusted","m",refundFact()));
        assertEquals(accepted,refunds(52).confirm("trusted","other",refundFact()));
        blocked(a,"pa");
        blocked(g,"rch");
        assertEquals("PAYMENT_REFUNDED",assertThrows(RechargeException.class,
                ()->new RechargePurchaseService(recharge(),core()).fulfill("b")).code());
        assertEquals(original,fulfill(b,"pb",53));
        error("REFERRAL_PAYMENT_REFUNDED",()->bridge(54).receiveFirstRecharge("b",INVITER));
        assertFalse(authorization().allowed("referral",submission(event(b))));
        assertFalse(rewards(55).auditFact(event(reg).fact()).fenced());
        fulfill(reg,"ra",56);
        assertEquals(new Quantity(5000,2),core().balance("reward-a"));
        assertEquals(new Quantity(200000,3),core().balance("reward-b"));
        assertEquals(new Quantity(0,0),core().balance("purchase-b"));
    }
    @Test void earlyRefundMatchesWithPaymentAndExplicitResumeFencesEvenAbsentRoleFacts(){
        rewardAccounts();
        var waiting=refunds(25).confirm("trusted","m",refundFact());
        assertEquals(RefundReceipt.Outcome.WAITING_PAYMENT,waiting.outcome());
        assertFences(false,false,false);
        paid(false);
        assertEquals(RefundReceipt.Outcome.MATCHED,refunds(31).refund("r").outcome());
        assertFalse(ack());
        assertFences(false,false,false);
        assertEquals(FirstRechargeObservation.Outcome.REFUNDED,
                new FirstRechargeQualificationService(referral(),recharge()).qualify("b").outcome());
        assertEquals(RefundReceipt.Outcome.MATCHED,refunds(32).resumeFence("r").outcome());
        assertFences(true,true,true);
        assertTrue(ack());
        for (var roleFact:ReferralRefundFence.facts("b")) {
            assertNull(rewards(33).auditFact(roleFact).original());
        }
        assertEquals("PAYMENT_REFUNDED",assertThrows(RechargeException.class,
                ()->new RechargePurchaseService(recharge(),core()).fulfill("b")).code());
        assertEquals("reward-a",event(bridge(34).receiveRegistration("b",INVITER)).accountId());
    }
    @Test void unauthorizedOrNonmatchingRefundNeverEstablishesFence(){
        firstRewardFixture();
        var a=bridge(40).receiveFirstRecharge("b",INVITER);
        assertEquals("REFUND_FORBIDDEN",assertThrows(RechargeException.class,
                ()->refunds(50).confirm("client","m",refundFact())).code());
        var mismatch=refunds(51).confirm("trusted","wrong",new RefundFact("wrong","b",new Money("CNY",9999,2),T.plusSeconds(20)));
        assertEquals(RefundReceipt.Outcome.AMOUNT_MISMATCH,mismatch.outcome());
        assertFences(false,false,false);
        fulfill(a,"pa",52);
        assertEquals(new Quantity(10000,2),core().balance("reward-a"));
        assertEquals(RefundReceipt.Outcome.MATCHED,refunds(53).confirm("trusted","m",refundFact()).outcome());
        assertFences(true,true,true);
    }
    @Test void partialFenceFailurePersistsRefundAndExplicitResumeDoesNotEraseLateGrant() throws Exception {
        firstRewardFixture();
        var a=bridge(40).receiveFirstRecharge("b",INVITER);
        var b=bridge(41).receiveFirstRecharge("b",INVITEE);
        sql("marketing.db","CREATE TRIGGER fail_invitee_fence BEFORE INSERT ON marketing_reward_fact_fence "+
                "WHEN NEW.domain='referral.first-recharge' AND NEW.fact_id='INVITEE:b' "+
                "BEGIN SELECT RAISE(ABORT,'referral test'); END");
        assertEquals("EVENT_STORAGE_FAILURE",assertThrows(EventException.class,
                ()->refunds(50).confirm("trusted","m",refundFact())).code());
        assertEquals(RefundReceipt.Outcome.MATCHED,refunds(51).refund("r").outcome());
        assertFalse(ack());
        assertFences(true,true,false);
        blocked(a,"pa");
        error("REFERRAL_PAYMENT_REFUNDED",()->bridge(52).receiveFirstRecharge("b",INVITEE));
        var late=fulfill(b,"pb",53);
        sql("marketing.db","DROP TRIGGER fail_invitee_fence");
        var recovered=refunds(54).resumeFence("r");
        assertEquals(T.plusSeconds(50),recovered.receivedAt());
        assertFences(true,true,true);
        assertTrue(ack());
        assertEquals(late,fulfill(b,"pb",55));
        assertEquals(new Quantity(200000,3),core().balance("reward-b"));
        assertEquals(RewardIntakeResult.State.PENDING,audit(a,"pa").selection().state());
        assertTrue(actualGrant(a).isEmpty());
    }
    @Test void historicalRechargeOnlyAcknowledgmentDoesNotProveReferralFences(){
        firstRewardFixture();
        var a=bridge(40).receiveFirstRecharge("b",INVITER);
        new RechargeRefundService(recharge(),clock(50),"trusted"::equals,rewards(50)::fenceFact)
                .confirm("trusted","m",refundFact());
        assertTrue(ack());
        assertFences(true,false,false);
        refunds(51).confirm("trusted","m",refundFact());
        assertFences(true,true,true);
        blocked(a,"pa");
        assertEquals(RefundReceipt.Outcome.MATCHED,refunds(52).confirm("trusted","m",refundFact()).outcome());
    }
    @Test void rechargeAcknowledgmentFailureDoesNotRemoveThreeCommittedFences() throws Exception {
        firstRewardFixture();
        var a=bridge(40).receiveFirstRecharge("b",INVITER);
        sql("rch.db","CREATE TRIGGER fail_refund_ack BEFORE INSERT ON recharge_refund_fence "+
                "BEGIN SELECT RAISE(ABORT,'referral test'); END");
        assertThrows(IllegalStateException.class,()->refunds(50).confirm("trusted","m",refundFact()));
        assertEquals(RefundReceipt.Outcome.MATCHED,refunds(51).refund("r").outcome());
        assertFalse(ack());
        assertFences(true,true,true);
        blocked(a,"pa");
        sql("rch.db","DROP TRIGGER fail_refund_ack");
        refunds(52).resumeFence("r");
        assertTrue(ack());
        assertFences(true,true,true);
    }
    @Test void alreadyAuthorizedRoleEventCannotCreateExecutableRewardAfterFence() throws Exception {
        firstRewardFixture();
        rewards(39);
        var authorized=new CountDownLatch(1);
        var proceed=new CountDownLatch(1);
        var realPolicy=authorization();
        var validator=new BusinessEventValidator((source,submission)->{
            boolean allowed=realPolicy.allowed(source,submission);
            if (allowed) {
                authorized.countDown();
                try {
                    if (!proceed.await(15,TimeUnit.SECONDS)) {
                        throw new AssertionError("Timed out waiting for fence");
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(ex);
                }
            }
            return allowed;
        },clock(40),List.of(ReferralMarketingBridge.FIRST_RECHARGE_SCHEMA));
        var delayed=new ReferralMarketingBridge(referral(),recharge(),accounts(),
                new PersistentRewardIntake(validator,rewards(40)));
        try (var pool=Executors.newSingleThreadExecutor()) {
            var pending=pool.submit(()->delayed.receiveFirstRecharge("b",INVITEE));
            try {
                assertTrue(authorized.await(15,TimeUnit.SECONDS));
                refunds(50).confirm("trusted","m",refundFact());
                assertFences(true,true,true);
            } finally {
                proceed.countDown();
            }
            var old=pending.get(15,TimeUnit.SECONDS);
            assertEquals(RewardIntakeResult.State.FAILED_FINAL,old.selections().getFirst().state());
            blocked(old,"pb");
            assertTrue(actualGrant(old).isEmpty());
        }
        assertEquals(new Quantity(0,3),core().balance("reward-b"));
    }
    @Test void originalInFlightClaimMayCommitLateButFenceBlocksNewSubmissions() throws Exception {
        firstRewardFixture();
        var a=bridge(40).receiveFirstRecharge("b",INVITER);
        var b=bridge(41).receiveFirstRecharge("b",INVITEE);
        var claimed=new CountDownLatch(1);
        var proceed=new CountDownLatch(1);
        try (var pool=Executors.newSingleThreadExecutor()) {
            var delayed=pool.submit(()->{
                var repository=rewards(42);
                var work=repository.begin(event(a).fact(),"pa");
                claimed.countDown();
                try {
                    if (!proceed.await(15,TimeUnit.SECONDS)) {
                        throw new AssertionError("Timed out waiting for refund");
                    }
                    var grant=core().grant(PersistentRewardFulfillment.requestFor(work.plan()));
                    repository.complete(event(a).fact(),"pa",grant);
                    return grant;
                } finally {
                    repository.endAttempt(event(a).fact(),"pa",work.attemptId());
                }
            });
            try {
                assertTrue(claimed.await(15,TimeUnit.SECONDS));
                refunds(50).confirm("trusted","m",refundFact());
                assertFences(true,true,true);
                assertEquals(RewardIntakeResult.State.UNKNOWN,audit(a,"pa").selection().state());
                assertTrue(actualGrant(a).isEmpty());
                assertNull(audit(a,"pa").completion());
                blocked(a,"pa");
                blocked(b,"pb");
                assertEquals("REWARD_CORRECTED",assertThrows(EventException.class,()->recover(a,"pa",51)).code());
            } finally {
                proceed.countDown();
            }
            var late=delayed.get(15,TimeUnit.SECONDS);
            assertEquals(late,actualGrant(a).orElseThrow());
            assertEquals(late,fulfill(a,"pa",52));
            assertEquals(RewardIntakeResult.State.SUCCEEDED,audit(a,"pa").selection().state());
        }
        assertEquals(new Quantity(10000,2),core().balance("reward-a"));
        assertEquals(new Quantity(0,3),core().balance("reward-b"));
    }

    @Test void refundOfLaterPaymentDoesNotFenceOriginalFirstPayment(){
        firstRewardFixture();
        var a=bridge(40).receiveFirstRecharge("b",INVITER);
        var b=bridge(41).receiveFirstRecharge("b",INVITEE);
        var orders=new RechargeService(recharge(),"CNY",2,Duration.ofMinutes(30),clock(0),accounts(),new RechargeAuthorization(){
            public boolean managePackage(String caller,String id){return true;}
            public boolean order(String caller,String id,OwnerRef owner,String account,OrderAction action){return true;}
        });
        orders.createOrder("app","o2","o2","p",B,"purchase-b");
        var later=new RechargePaymentService(recharge(),clock(45),"trusted"::equals).confirm("trusted","m2",
                new PaymentFact("later","o2",PRICE,T.plusSeconds(15)));
        assertEquals(PaymentReceipt.Outcome.ACCEPTED,later.outcome());
        assertFalse(later.first());
        assertEquals(RefundReceipt.Outcome.MATCHED,refunds(50).confirm("trusted","r2",
                new RefundFact("r2","later",PRICE,T.plusSeconds(20))).outcome());
        assertTrue(refundFence(51).status("later").complete());
        assertTrue(reversal(51).reverse("r2",INVITER).isEmpty());
        assertTrue(reversal(51).reverse("r2",INVITEE).isEmpty());
        assertFences(false,false,false);
        fulfill(a,"pa",52);
        fulfill(b,"pb",53);
        assertEquals(new Quantity(10000,2),core().balance("reward-a"));
        assertEquals(new Quantity(200000,3),core().balance("reward-b"));
    }
    @Test void concurrentRefundMessagesConvergeOnOriginalReceiptAndAllFences() throws Exception {
        firstRewardFixture();
        var a=bridge(40).receiveFirstRecharge("b",INVITER);
        var b=bridge(41).receiveFirstRecharge("b",INVITEE);
        rewards(42);
        var start=new CountDownLatch(1);
        RefundReceipt original;
        try (var pool=Executors.newFixedThreadPool(3)) {
            var one=pool.submit(()->{start.await();return refunds(50).confirm("trusted","m",refundFact());});
            var two=pool.submit(()->{start.await();return refunds(51).confirm("trusted","m",refundFact());});
            var three=pool.submit(()->{start.await();return refunds(52).confirm("trusted","other",refundFact());});
            start.countDown();
            original=one.get(15,TimeUnit.SECONDS);
            assertEquals(original,two.get(15,TimeUnit.SECONDS));
            assertEquals(original,three.get(15,TimeUnit.SECONDS));
        }
        assertEquals(original,refunds(53).refund("r"));
        assertEquals(RefundReceipt.Outcome.MATCHED,original.outcome());
        assertTrue(ack());
        assertFences(true,true,true);
        blocked(a,"pa");
        blocked(b,"pb");
        assertEquals(1,recharge().read(tx->tx.refundsByPayment("b")).size());
        assertEquals(new Quantity(0,2),core().balance("reward-a"));
        assertEquals(new Quantity(0,3),core().balance("reward-b"));
    }

    private ReferralRefundReversal reversal(long at){
        return new ReferralRefundReversal(recharge(),rewards(at),core(),clock(at));
    }

    @Test void refundReversesBothOriginalRoleBatchesIndependentlyAndKeepsRegistration(){
        firstRewardFixture();
        publish("ra",ReferralMarketingBridge.REGISTRATION_SCHEMA,INVITER,2,false,5000,5000,1000,0,List.of());
        var reg=bridge(39).receiveRegistration("b",INVITER);
        fulfill(reg,"ra",40);
        var a=bridge(41).receiveFirstRecharge("b",INVITER);
        var b=bridge(42).receiveFirstRecharge("b",INVITEE);
        var ga=fulfill(a,"pa",43);
        var gb=fulfill(b,"pb",44);
        var purchase=new RechargePurchaseService(recharge(),core()).fulfill("b");
        var gift=rechargeGift();
        fulfill(gift,"rch",45);
        refunds(50).confirm("trusted","m",refundFact());
        var ra=reversal(51).reverse("r",INVITER).getFirst();
        assertEquals(ReferralRefundReversal.State.REVOKED,ra.state());
        assertEquals(new Quantity(0,2),ra.responsibility().remaining());
        assertEquals(new Quantity(5000,2),core().balance("reward-a"));
        assertEquals(new Quantity(200000,3),core().balance("reward-b"));
        var rb=reversal(52).reverse("r",INVITEE).getFirst();
        assertEquals(ReferralRefundReversal.State.REVOKED,rb.state());
        assertEquals(new Quantity(0,3),core().balance("reward-b"));
        assertEquals(ra,reversal(53).reverse("r",INVITER).getFirst());
        assertEquals(rb,reversal(54).reverse("r",INVITEE).getFirst());
        assertEquals(ga,actualGrant(a).orElseThrow());
        assertEquals(gb,actualGrant(b).orElseThrow());
        assertEquals(1,audit(a,"pa").corrections().size());
        assertEquals(1,audit(b,"pb").corrections().size());
        assertFalse(rewards(55).auditFact(event(reg).fact()).fenced());
        assertEquals(new Quantity(1200,0),core().balance("purchase-b"));
        assertEquals(purchase.id(),new RechargePurchaseService(recharge(),core()).recover("b").id());
        assertTrue(rewards(55).auditFact(event(gift).fact()).fenced());
        assertNull(rewards(55).readFullRevocation(event(gift).fact(),"rch"));
    }

    @Test void refundCorrectionWaitsForOriginalInFlightReceiptAndCancelsNeverClaimedRole(){
        firstRewardFixture();
        var a=bridge(40).receiveFirstRecharge("b",INVITER);
        var b=bridge(41).receiveFirstRecharge("b",INVITEE);
        var repo=rewards(42);
        var work=repo.begin(event(a).fact(),"pa");
        refunds(50).confirm("trusted","m",refundFact());
        assertTrue(actualGrant(a).isEmpty());
        assertEquals(ReferralRefundReversal.State.WAIT_EXECUTION,reversal(51).reverse("r",INVITER).getFirst().state());
        assertEquals(ReferralRefundReversal.State.NOT_GRANTED,reversal(52).reverse("r",INVITEE).getFirst().state());
        assertEquals(RewardIntakeResult.State.UNKNOWN,audit(a,"pa").selection().state());
        var grant=core().grant(PersistentRewardFulfillment.requestFor(work.plan()));
        repo.endAttempt(event(a).fact(),"pa",work.attemptId());
        assertNull(audit(a,"pa").completion());
        assertEquals(ReferralRefundReversal.State.REVOKED,reversal(53).reverse("r",INVITER).getFirst().state());
        assertEquals(grant.id(),audit(a,"pa").completion().grantId());
        assertEquals(new Quantity(0,2),core().balance("reward-a"));
        assertTrue(actualGrant(b).isEmpty());
    }

    @Test void correctionRequiresMatchedRefundAndNotMerelyHistoricalAcknowledgment(){
        firstRewardFixture();
        var a=bridge(40).receiveFirstRecharge("b",INVITER);
        fulfill(a,"pa",41);
        assertEquals("REFUND_NOT_FOUND",assertThrows(RechargeException.class,()->reversal(42).reverse("r",INVITER)).code());
        refunds(43).confirm("trusted","wrong",new RefundFact("wrong","b",new Money("CNY",9999,2),T.plusSeconds(20)));
        assertEquals("REFUND_NOT_MATCHED",assertThrows(RechargeException.class,()->reversal(44).reverse("wrong",INVITER)).code());
        new RechargeRefundService(recharge(),clock(50),"trusted"::equals,rewards(50)::fenceFact)
                .confirm("trusted","m",refundFact());
        error("REFERRAL_REFUND_FENCE_INCOMPLETE",()->reversal(51).reverse("r",INVITER));
        assertEquals(new Quantity(10000,2),core().balance("reward-a"));
        refunds(52).resumeFence("r");
        assertEquals(ReferralRefundReversal.State.REVOKED,reversal(53).reverse("r",INVITER).getFirst().state());
        assertTrue(reversal(54).reverse("r",INVITEE).isEmpty());
    }

    @Test void consumedOriginalBatchKeepsFullResponsibilityWithoutTouchingLaterOrOtherRole(){
        firstRewardFixture();
        var a=bridge(40).receiveFirstRecharge("b",INVITER);
        var b=bridge(41).receiveFirstRecharge("b",INVITEE);
        fulfill(a,"pa",42);
        fulfill(b,"pb",43);
        core().consume(new ConsumptionRequest("fixture","consume-a","reward-a",new Quantity(1000,2),
                "test",new SourceRef("test","consume","a")));
        publish("ra",ReferralMarketingBridge.REGISTRATION_SCHEMA,INVITER,2,false,5000,5000,1000,0,List.of());
        var reg=bridge(44).receiveRegistration("b",INVITER);
        fulfill(reg,"ra",45);
        refunds(50).confirm("trusted","m",refundFact());
        var ra=reversal(51).reverse("r",INVITER).getFirst();
        assertEquals(ReferralRefundReversal.State.WAIT_COORDINATION,ra.state());
        assertEquals(new Quantity(10000,2),ra.responsibility().remaining());
        assertEquals(new Quantity(1000,2),ra.revocation().shortfall().current().consumed());
        assertEquals(new Quantity(14000,2),core().balance("reward-a"));
        assertEquals(ReferralRefundReversal.State.REVOKED,reversal(52).reverse("r",INVITEE).getFirst().state());
        assertEquals(ra,reversal(53).reverse("r",INVITER).getFirst());
        assertEquals(new Quantity(14000,2),core().balance("reward-a"));
        assertEquals(new Quantity(0,3),core().balance("reward-b"));
    }

    @Test void committedCoreRevokeRecoversAfterMarketingWriteFailureWithoutBlockingOtherRole() throws Exception {
        firstRewardFixture();
        var a=bridge(40).receiveFirstRecharge("b",INVITER);
        var b=bridge(41).receiveFirstRecharge("b",INVITEE);
        fulfill(a,"pa",42);
        fulfill(b,"pb",43);
        refunds(50).confirm("trusted","m",refundFact());
        sql("marketing.db","CREATE TRIGGER fail_inviter_revoke BEFORE INSERT ON marketing_reward_revocation "+
                "WHEN NEW.fact_id='INVITER:b' BEGIN SELECT RAISE(ABORT,'referral test'); END");
        assertThrows(EventException.class,()->reversal(51).reverse("r",INVITER));
        assertEquals(new Quantity(0,2),core().balance("reward-a"));
        assertNull(rewards(52).readFullRevocation(event(a).fact(),"pa"));
        var snap=audit(a,"pa");
        var request=PersistentRewardCorrection.fullRequestFor(snap.selection().plan(),snap.completion());
        var receipt=core().findRevocation(request.caller(),request.requestId()).orElseThrow();
        assertEquals(ReferralRefundReversal.State.REVOKED,reversal(52).reverse("r",INVITEE).getFirst().state());
        sql("marketing.db","DROP TRIGGER fail_inviter_revoke");
        var resumed=reversal(53).reverse("r",INVITER).getFirst();
        assertEquals(receipt.id(),resumed.revocation().receiptId());
        assertEquals(resumed,reversal(54).reverse("r",INVITER).getFirst());
    }

    private ReferralRewardAudit referralAudit(){
        return new ReferralRewardAudit(referral(),recharge(),rewards(100),core());
    }

    @Test void auditTracksHistoricalQualificationAndIndependentOriginalRefundResponsibility(){
        firstRewardFixture();
        publish("ra",ReferralMarketingBridge.REGISTRATION_SCHEMA,INVITER,2,false,5000,5000,1000,0,List.of());
        var reg=bridge(39).receiveRegistration("b",INVITER);
        var a=bridge(41).receiveFirstRecharge("b",INVITER);
        var b=bridge(42).receiveFirstRecharge("b",INVITEE);
        fulfill(a,"pa",43);
        fulfill(b,"pb",44);
        core().consume(new ConsumptionRequest("fixture","consume-a","reward-a",new Quantity(1000,2),
                "test",new SourceRef("test","consume","a")));
        fulfill(reg,"ra",45);
        refunds(50).confirm("trusted","m",refundFact());
        reversal(51).reverse("r",INVITER);
        reversal(52).reverse("r",INVITEE);
        var report=referralAudit().payment("b");
        assertEquals(ReferralRewardAudit.Status.WAITING,report.status());
        assertFalse(report.refundResponsibilitySettled());
        assertEquals("b",report.registration().fact().registrationId());
        assertEquals("a",report.registration().inviterRegistration().registrationId());
        assertEquals("b",report.firstRecharge().qualification().payment().paymentId());
        assertTrue(report.fences().complete());
        assertTrue(report.fenceAcknowledged());
        assertEquals(RefundReceipt.Outcome.MATCHED,report.refunds().getFirst().outcome());
        assertEquals(new Quantity(10000,2),report.roles().get(0).campaigns().getFirst().remaining());
        assertEquals(new Quantity(0,3),report.roles().get(1).campaigns().getFirst().remaining());
        assertTrue(report.roles().get(1).responsibilitySettled());
        assertEquals(ReferralRewardAudit.Status.MATCHED,report.roles().get(1).status());
        var registration=referralAudit().registration("b");
        assertEquals(ReferralRewardAudit.Status.WAITING,registration.status());
        assertEquals(1,registration.roles().getFirst().campaigns().size());
        assertEquals(new Quantity(14000,2),core().balance("reward-a"));
        assertEquals(report,referralAudit().payment("b"));
    }

    @Test void auditDoesNotResolveQualifyReceiveOrClaimAndDistinguishesNoActivity(){
        rewardAccounts();
        paid(true);
        var before=referralAudit().payment("b");
        assertEquals(ReferralRewardAudit.Status.WAITING,before.status());
        assertEquals(ReferralRewardAudit.Intake.NOT_RECEIVED,before.roles().getFirst().intake());
        assertNull(rewards(40).auditFact(ReferralRefundFence.facts("b").get(1)).original());
        bridge(40).receiveFirstRecharge("b",INVITER);
        var noActivity=referralAudit().payment("b");
        assertEquals(ReferralRewardAudit.Intake.NO_ACTIVITY,noActivity.roles().getFirst().intake());
        assertTrue(noActivity.roles().getFirst().decisions().isEmpty());
        assertEquals(ReferralRewardAudit.Intake.NOT_RECEIVED,noActivity.roles().get(1).intake());
        assertEquals(new Quantity(0,2),core().balance("reward-a"));
        assertFalse(refundFence(50).status("b").complete());
    }

    @Test void auditDistinguishesUnknownAndActualUnrecordedGrantWithoutRepair(){
        firstRewardFixture();
        var a=bridge(40).receiveFirstRecharge("b",INVITER);
        var repo=rewards(41);
        var work=repo.begin(event(a).fact(),"pa");
        refunds(50).confirm("trusted","m",refundFact());
        var waiting=referralAudit().payment("b");
        assertFalse(waiting.refundResponsibilitySettled());
        assertEquals(ReferralRewardAudit.Status.WAITING,waiting.roles().getFirst().status());
        var grant=core().grant(PersistentRewardFulfillment.requestFor(work.plan()));
        repo.endAttempt(event(a).fact(),"pa",work.attemptId());
        var anomaly=referralAudit().payment("b");
        assertEquals(ReferralRewardAudit.Status.ANOMALY,anomaly.status());
        assertFalse(anomaly.refundResponsibilitySettled());
        assertNull(audit(a,"pa").completion());
        assertEquals(grant,actualGrant(a).orElseThrow());
        reversal(51).reverse("r",INVITER);
        var settled=referralAudit().payment("b");
        assertTrue(settled.refundResponsibilitySettled());
        assertEquals(ReferralRewardAudit.Status.MATCHED,settled.status());
        assertEquals(new Quantity(0,2),core().balance("reward-a"));
    }

    @Test void auditReportsOriginalQualificationRejectionsAndBudgetWithoutReplanning(){
        publish("small",ReferralMarketingBridge.FIRST_RECHARGE_SCHEMA,INVITER,2,true,1,1,1000,0,List.of());
        rewardAccounts();
        paid(true);
        bridge(40).receiveFirstRecharge("b",INVITER);
        bridge(41).receiveFirstRecharge("b",INVITEE);
        var report=referralAudit().payment("b");
        var a=report.roles().getFirst();
        var b=report.roles().get(1);
        assertEquals(ReferralRewardAudit.Intake.SELECTED,a.intake());
        assertEquals(RewardIntakeResult.State.BUDGET_INSUFFICIENT,a.campaigns().getFirst().audit().snapshot().selection().state());
        assertEquals(ReferralRewardAudit.Intake.NOT_SELECTED,b.intake());
        assertEquals(QualificationDecision.Outcome.CONDITION_NOT_MATCHED,b.decisions().getFirst().outcome());
        assertEquals(ReferralRewardAudit.Status.MATCHED,report.status());
        assertEquals(new Quantity(0,2),core().balance("reward-a"));
        assertEquals(new Quantity(0,3),core().balance("reward-b"));
    }

    @Test void auditFlagsLegacyAcknowledgmentAndDoesNotRepairMissingFences(){
        firstRewardFixture();
        var a=bridge(40).receiveFirstRecharge("b",INVITER);
        fulfill(a,"pa",41);
        new RechargeRefundService(recharge(),clock(50),"trusted"::equals,rewards(50)::fenceFact)
                .confirm("trusted","m",refundFact());
        var report=referralAudit().payment("b");
        assertEquals(ReferralRewardAudit.Status.ANOMALY,report.status());
        assertTrue(report.fenceAcknowledged());
        assertFalse(report.fences().complete());
        assertFalse(report.refundResponsibilitySettled());
        assertTrue(report.findings().stream().anyMatch(f->f.code().equals("REFERRAL_REFUND_FENCE_MISSING")));
        assertFences(true,false,false);
        assertEquals(new Quantity(10000,2),core().balance("reward-a"));
    }

    @Test void auditFlagsCommittedButUnrecordedCoreRevokeAndOnlyExplicitReversalRepairs() throws Exception {
        firstRewardFixture();
        var a=bridge(40).receiveFirstRecharge("b",INVITER);
        fulfill(a,"pa",41);
        refunds(50).confirm("trusted","m",refundFact());
        sql("marketing.db","CREATE TRIGGER fail_audit_revoke BEFORE INSERT ON marketing_reward_revocation "+
                "WHEN NEW.fact_id='INVITER:b' BEGIN SELECT RAISE(ABORT,'audit fixture'); END");
        assertThrows(EventException.class,()->reversal(51).reverse("r",INVITER));
        var report=referralAudit().payment("b");
        assertEquals(ReferralRewardAudit.Status.ANOMALY,report.status());
        assertFalse(report.refundResponsibilitySettled());
        var campaign=report.roles().getFirst().campaigns().getFirst();
        assertEquals(new Quantity(10000,2),campaign.audit().coreRevoked());
        assertEquals(new Quantity(0,2),campaign.audit().marketingRevoked());
        assertNull(campaign.remaining());
        assertNull(audit(a,"pa").full());
        sql("marketing.db","DROP TRIGGER fail_audit_revoke");
        reversal(52).reverse("r",INVITER);
        assertTrue(referralAudit().payment("b").refundResponsibilitySettled());
    }

    @Test void frozenOriginalRoleKeepsFullResponsibilityUntilExplicitReleaseThenRecoversOriginalBatch() {
        firstRewardFixture();
        var a=bridge(40).receiveFirstRecharge("b",INVITER);
        var b=bridge(41).receiveFirstRecharge("b",INVITEE);
        var grant=fulfill(a,"pa",42);
        fulfill(b,"pb",43);
        var store=new SqliteGrantStore(temp.resolve("core.db"));
        var source=new SourceRef("test","reservation","original-inviter");
        var frozen=new GrantService(store,clock(45)).freeze(new Reservation.Freeze("fixture","freeze-a","reward-a",
                new Quantity(1000,2),"test",source,null));
        assertEquals(grant.batches().getFirst().id(),frozen.allocations().getFirst().batchId());
        refunds(50).confirm("trusted","m",refundFact());
        var pending=reversal(51).reverse("r",INVITER).getFirst();
        assertEquals(ReferralRefundReversal.State.WAIT_COORDINATION,pending.state());
        assertEquals(new Quantity(10000,2),pending.responsibility().remaining());
        assertEquals(new Quantity(1000,2),pending.revocation().shortfall().current().frozen());
        assertEquals(new Quantity(9000,2),core().balance("reward-a"));
        assertEquals(ReferralRefundReversal.State.REVOKED,reversal(52).reverse("r",INVITEE).getFirst().state());
        assertEquals(new Quantity(1000,2),core().findReservation(frozen.id()).orElseThrow().remaining());
        assertFalse(referralAudit().payment("b").refundResponsibilitySettled());
        var lateCore=new GrantService(new SqliteGrantStore(temp.resolve("core.db")),clock(110));
        lateCore.act(new Reservation.Action("fixture","release-a","reward-a",frozen.id(),
                new Quantity(1000,2),source,Reservation.Mode.RELEASE));
        var result=new ReferralRefundReversal(recharge(),rewards(111),lateCore,clock(111)).reverse("r",INVITER).getFirst();
        assertEquals(ReferralRefundReversal.State.REVOKED,result.state());
        assertEquals(grant,actualGrant(a).orElseThrow());
        assertEquals(new Quantity(0,2),lateCore.balance("reward-a"));
        assertTrue(new ReferralRewardAudit(referral(),recharge(),rewards(112),lateCore).payment("b").refundResponsibilitySettled());
        var ledger=new LedgerService(new SqliteGrantStore(temp.resolve("core.db")),clock(112));
        assertEquals(Ledger.Status.PASS,ledger.audit("reward-a").status());
        assertEquals(Ledger.Status.PASS,ledger.audit("reward-b").status());
    }

    @Test void expiredOriginalRoleCannotReclaimAnotherBatchAndRemainsUnsettledOnIndependentLedger() {
        firstRewardFixture();
        var a=bridge(40).receiveFirstRecharge("b",INVITER);
        var b=bridge(41).receiveFirstRecharge("b",INVITEE);
        var grant=fulfill(a,"pa",42);
        fulfill(b,"pb",43);
        refunds(50).confirm("trusted","m",refundFact());
        assertEquals(ReferralRefundReversal.State.REVOKED,reversal(51).reverse("r",INVITEE).getFirst().state());
        var time=30L*86400+11;
        var store=new SqliteGrantStore(temp.resolve("core.db"));
        var late=new GrantService(store,clock(time));
        var shortage=new ReferralRefundReversal(recharge(),rewards(time),late,clock(time)).reverse("r",INVITER).getFirst();
        assertEquals(ReferralRefundReversal.State.WAIT_COORDINATION,shortage.state());
        assertEquals(new Quantity(10000,2),shortage.responsibility().remaining());
        assertEquals(grant.batches().getFirst().id(),shortage.revocation().shortfall().batchId());
        assertEquals(new Quantity(10000,2),shortage.revocation().shortfall().current().expired());
        assertEquals(new Quantity(0,2),shortage.revocation().shortfall().current().revoked());
        var report=new ReferralRewardAudit(referral(),recharge(),rewards(time),late).payment("b");
        assertEquals(ReferralRewardAudit.Status.WAITING,report.status());
        assertFalse(report.refundResponsibilitySettled());
        assertTrue(report.roles().get(1).responsibilitySettled());
        var ledger=new LedgerService(store,clock(time));
        assertEquals(Ledger.Status.PASS,ledger.audit("reward-a").status());
        assertEquals(Ledger.Status.PASS,ledger.audit("reward-b").status());
    }
}
