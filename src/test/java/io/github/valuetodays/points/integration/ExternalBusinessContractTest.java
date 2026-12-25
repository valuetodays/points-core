package io.github.valuetodays.points.integration;

import io.github.valuetodays.points.application.*;
import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.infrastructure.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** External use-case fixtures: only existing application contracts; no SQL or internal ledger writes. */
class ExternalBusinessContractTest {
    @TempDir Path directory;
    private static final Instant T = Instant.parse("2026-12-25T00:00:00Z");
    private Path db() { return directory.resolve("points.sqlite"); }
    private GrantService core(Instant at) { return new GrantService(new SqliteGrantStore(db()), Clock.fixed(at, ZoneOffset.UTC)); }
    private LedgerService ledger(Instant at) { return new LedgerService(new SqliteGrantStore(db()), Clock.fixed(at, ZoneOffset.UTC)); }
    private void provision(String account, String type, String owner, int scale) {
        var accounts=new AccountService(new SqliteGrantStore(db()),Clock.fixed(T,ZoneOffset.UTC));
        var request=new AccountLifecycle.Open("external-provisioning","open:"+account,account,new OwnerRef(type,owner),scale,
                source("external-provisioning","account",account));
        var receipt=accounts.open(request);
        assertEquals(receipt,accounts.open(request));
        assertEquals(receipt.account(),accounts.account(account));
        assertTrue(ledger(T).page(new Ledger.Filter(account)).transactions().isEmpty());
    }
    private Quantity q(long n) { return new Quantity(n,0); }
    private SourceRef source(String domain,String type,String ref) { return new SourceRef(domain,type,ref); }
    private GrantItem item(String nature,SourceRef src,long units,Instant start,Instant end,UsageScope scope) {
        return new GrantItem(nature,src,q(units),new ValidityIntent(start,end),scope);
    }
    private GrantReceipt issue(Instant at,String caller,String key,String account,GrantItem... items) {
        return core(at).grant(new GrantRequest(caller,key,account,List.of(items)));
    }
    private void error(String code,Runnable operation) {
        assertEquals(code,assertThrows(DomainException.class,operation::run).code());
    }
    private void healthy(String account,Instant at,long available) {
        assertEquals(q(available),core(at).balance(account));
        assertEquals(q(available),ledger(at).historical(account,at).available());
        assertEquals(Ledger.Status.PASS,ledger(at).audit(account).status());
    }

    // A toy external rule; amount, eligibility, key and deadline are business inputs.
    private record Activity(String version,long units,Duration lifetime,boolean active) {}
    private Optional<GrantReceipt> award(Activity rule,String event,String account,Instant occurred,Instant delivered) {
        if (!rule.active()) {
            return Optional.empty();
        }
        return Optional.of(issue(delivered,"marketing",rule.version()+":"+event,account,
                item("gift",source("marketing",rule.version(),event),rule.units(),null,
                        occurred.plus(rule.lifetime()),UsageScope.ANY)));
    }

    @Test void configurationChangeAndUnknownActivityNeedNoCoreBranch() {
        provision("user","person","u1",0);
        var old=new Activity("login-v1",10,Duration.ofDays(1),true);
        var next=new Activity("novel-event-v2",25,Duration.ofDays(7),true);
        var paused=new Activity("paused-v1",999,Duration.ofDays(1),false);
        var first=award(old,"event-1","user",T,T).orElseThrow();
        assertEquals(first,award(old,"event-1","user",T,T.plusSeconds(1)).orElseThrow());
        assertTrue(award(paused,"event-2","user",T,T).isEmpty());
        var second=award(next,"event-3","user",T,T.plusSeconds(2)).orElseThrow();
        assertEquals(25,second.batches().getFirst().originalQuantity().units());
        assertEquals(T.plus(Duration.ofDays(7)),second.windows().getFirst().intent().expiresAt());
        assertEquals(2,ledger(T.plusSeconds(3)).page(new Ledger.Filter("user")).transactions().size());
        healthy("user",T.plusSeconds(3),35);
        healthy("user",T.plus(Duration.ofDays(1)),25);
    }

    @Test void rechargeBaseAndBonusAreDistinctAssetsAndCorrectionDoesNotTouchBase() {
        provision("wallet","person","u2",0);
        var paid=source("payments","order","order-100");
        var bonus=source("marketing","recharge-offer","order-100");
        var g=issue(T,"recharge","order-100","wallet",
                item("paid",paid,100,null,null,UsageScope.ANY),
                item("gift",bonus,20,null,T.plusSeconds(60),UsageScope.ANY));
        var c=core(T.plusSeconds(1));
        var filter=new Ledger.Filter("wallet",Set.of(Ledger.Type.GRANT),null,bonus,null,null,50,null);
        var found=ledger(T).page(filter).transactions().getFirst();
        assertEquals(2,found.details().size());
        assertEquals(g.id(),found.ref().id());
        c.revoke(new Correction.Revoke("recharge","cancel-bonus","wallet",g.id(),
                List.of(new ConsumptionAllocation(g.batches().get(1).id(),q(20))),bonus));
        var spend=c.consume(new ConsumptionRequest("service","run","wallet",q(30),null,source("service","usage","run")));
        assertEquals(g.batches().getFirst().id(),spend.allocations().getFirst().batchId());
        c.refund(new Correction.Refund("service","refund-run","wallet",Correction.OriginalKind.CONSUMPTION,
                spend.id(),q(30),source("service","refund","run")));
        healthy("wallet",T.plusSeconds(2),100);
    }

    @Test void invitationTwoRecipientsAreIndependentAndPartialFailureCanBeRetried() {
        provision("inviter","person","u-inviter",0);
        var ref=source("growth","qualified-invitation","invite-7");
        var first=issue(T,"growth","invite-7:inviter","inviter",new GrantItem("gift",ref,q(40)));
        error("ACCOUNT_NOT_FOUND",()->issue(T,"growth","invite-7:invitee","invitee",new GrantItem("gift",ref,q(15))));
        healthy("inviter",T,40);
        assertTrue(core(T).findGrant("growth","invite-7:invitee").isEmpty());
        provision("invitee","person","u-invitee",0);
        assertEquals(first,issue(T.plusSeconds(1),"growth","invite-7:inviter","inviter",new GrantItem("gift",ref,q(40))));
        issue(T.plusSeconds(1),"growth","invite-7:invitee","invitee",new GrantItem("gift",ref,q(15)));
        error("IDEMPOTENCY_CONFLICT",()->issue(T.plusSeconds(2),"growth","invite-7:inviter","invitee",new GrantItem("gift",ref,q(40))));
        assertTrue(ledger(T.plusSeconds(2)).detail("invitee",new Ledger.Ref(Ledger.Type.GRANT,first.id())).isEmpty());
        healthy("inviter",T.plusSeconds(2),40);
        healthy("invitee",T.plusSeconds(2),15);
    }

    @Test void subscriptionPeriodsAndEntitlementScopeAreExternalFacts() {
        provision("subscriber","person","u3",0);
        var scope=UsageScope.only(Set.of("token.text","token.video"));
        var period1=issue(T,"membership","period-1","subscriber",
                item("subscription-credit",source("membership","cycle","period-1"),100,T.plusSeconds(10),T.plusSeconds(60),scope));
        issue(T,"membership","period-2","subscriber",
                item("subscription-credit",source("membership","cycle","period-2"),150,T.plusSeconds(60),T.plusSeconds(120),scope));
        assertEquals(q(250),core(T).snapshot("subscriber").pending());
        healthy("subscriber",T,0);
        var c=core(T.plusSeconds(10));
        var src=source("entitlements","usage","request-1");
        error("INSUFFICIENT_ELIGIBLE_BALANCE",()->c.consume(new ConsumptionRequest("entitlements","not-allowed","subscriber",q(1),"storage",src)));
        var spend=c.consume(new ConsumptionRequest("entitlements","text-1","subscriber",q(40),"token.text",src));
        assertEquals(period1.batches().getFirst().id(),spend.allocations().getFirst().batchId());
        healthy("subscriber",T.plusSeconds(11),60);
        healthy("subscriber",T.plusSeconds(60),150);
        healthy("subscriber",T.plusSeconds(120),0);
    }

    // Authorization is deliberately outside points-core; callers choose one account.
    private ConsumptionReceipt teamSpend(Set<String> authorizedMembers,String member,String account,long units,String key) {
        if (!authorizedMembers.contains(member)) {
            throw new IllegalArgumentException("EXTERNAL_MEMBER_DENIED");
        }
        return core(T.plusSeconds(1)).consume(new ConsumptionRequest("team-service",key,account,q(units),"compute",
                source("team","member-job",member+":"+key)));
    }

    @Test void organizationAccountDoesNotBorrowPersonalOrOtherTeamAccount() {
        provision("personal","person","member-1",0);
        provision("team","organization","org-1",0);
        provision("team-project","organization","org-1",0);
        var ref=source("funding","allocation","batch");
        issue(T,"funding","personal","personal",new GrantItem("paid",ref,q(500)));
        issue(T,"funding","team","team",new GrantItem("paid",ref,q(60)));
        issue(T,"funding","project","team-project",new GrantItem("paid",ref,q(100)));
        assertEquals("EXTERNAL_MEMBER_DENIED",assertThrows(IllegalArgumentException.class,
                ()->teamSpend(Set.of("member-1"),"other","team",10,"unauthorized")).getMessage());
        error("INSUFFICIENT_BALANCE",()->teamSpend(Set.of("member-1"),"member-1","team",70,"too-much"));
        teamSpend(Set.of("member-1"),"member-1","team",35,"job-1");
        healthy("team",T.plusSeconds(2),25);
        healthy("personal",T.plusSeconds(2),500);
        healthy("team-project",T.plusSeconds(2),100);
        assertEquals(2,ledger(T.plusSeconds(2)).page(new Ledger.Filter("team")).transactions().size());
    }

    @Test void usageBasedBillingCanSettleAndRefundAfterOriginalExpiry() {
        provision("meter","person","u4",0);
        var src=source("usage-billing","task","job-7");
        issue(T,"membership","credit","meter",
                item("gift",source("membership","period","p1"),100,null,T.plusSeconds(10),UsageScope.ANY));
        var f=core(T.plusSeconds(1)).freeze(new Reservation.Freeze("usage-billing","estimate","meter",q(50),"new-render-purpose",src,T.plusSeconds(20)));
        var later=core(T.plusSeconds(11));
        var settled=later.act(new Reservation.Action("usage-billing","final","meter",f.id(),q(30),src,Reservation.Mode.FINAL));
        assertEquals(q(30),settled.settledAfter());
        assertEquals(q(20),settled.releasedAfter());
        assertEquals(q(0),settled.remainingAfter());
        later.refund(new Correction.Refund("usage-billing","refund","meter",Correction.OriginalKind.SETTLEMENT,settled.id(),q(10),src));
        healthy("meter",T.plusSeconds(12),0);
        var snap=ledger(T.plusSeconds(12)).historical("meter",T.plusSeconds(12)).assets().getFirst();
        assertEquals(q(20),snap.consumed());
        assertEquals(q(80),snap.expired());
        assertEquals(q(30),snap.registeredExpired());
        assertTrue(later.findReservation(f.id()).orElseThrow().closed());
    }

    @Test void newOwnerSourceNatureAndPurposeWithFractionalUnitsRequireNoEnumChange() {
        provision("future","future-owner-type","unseen-owner",2);
        var ref=source("future-business","new-reward","event-a");
        var req=new GrantRequest("future-service","a","future",List.of(new GrantItem("new-nature",ref,
                Quantity.parse(2,"12.34"),ValidityIntent.IMMEDIATE_PERMANENT,UsageScope.only(Set.of("unseen-purpose")))));
        var original=core(T).grant(req);
        var reopened=core(T.plusSeconds(1));
        assertEquals(original,reopened.findGrant("future-service","a").orElseThrow());
        assertEquals(original,reopened.grant(req));
        error("INSUFFICIENT_ELIGIBLE_BALANCE",()->reopened.consume(new ConsumptionRequest("future-service","wrong","future",Quantity.parse(2,"1.00"),"other",ref)));
        reopened.consume(new ConsumptionRequest("future-service","right","future",Quantity.parse(2,"2.34"),"unseen-purpose",ref));
        assertEquals(Quantity.parse(2,"10.00"),reopened.balance("future"));
        assertEquals(Ledger.Status.PASS,ledger(T.plusSeconds(2)).audit("future").status());
        assertEquals(2,ledger(T.plusSeconds(2)).page(new Ledger.Filter("future")).transactions().size());
    }

    @Test void recoveryAfterLostResponseUsesOriginalRequestNotAnotherGrant() {
        provision("wallet","person","u5",0);
        var req=new GrantRequest("external","event-unique","wallet",List.of(new GrantItem("gift",source("external","event","evt"),q(45))));
        core(T).grant(req); // The external caller intentionally discards the response.
        var restarted=core(T.plusSeconds(5));
        var observed=restarted.findGrant("external","event-unique").orElseThrow();
        assertEquals(observed,restarted.grant(req));
        error("IDEMPOTENCY_CONFLICT",()->restarted.grant(new GrantRequest("external","event-unique","wallet",
                List.of(new GrantItem("gift",source("external","event","evt"),q(46))))));
        assertEquals(1,ledger(T.plusSeconds(5)).page(new Ledger.Filter("wallet")).transactions().size());
        healthy("wallet",T.plusSeconds(5),45);
    }
}
