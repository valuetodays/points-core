package io.github.valuetodays.points.marketing.infrastructure;

import io.github.valuetodays.points.application.*;
import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.infrastructure.SqliteGrantStore;
import io.github.valuetodays.points.marketing.application.*;
import io.github.valuetodays.points.marketing.domain.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.valuetodays.points.marketing.application.RewardIntakeResult.State.*;

class RewardFulfillmentTest {
    @TempDir Path temp;
    private static final Instant T=Instant.EPOCH;
    private static final EventSchema SCHEMA=new EventSchema("registration.completed",1,"registration",Map.of());
    private Path marketingDb() { return temp.resolve("marketing.db"); }
    private Path coreDb() { return temp.resolve("points.db"); }
    private Clock clock(Instant at) { return Clock.fixed(at,ZoneOffset.UTC); }
    private GrantService core(Instant at) { return new GrantService(new SqliteGrantStore(coreDb()),clock(at)); }
    private LedgerService ledger(Instant at) { return new LedgerService(new SqliteGrantStore(coreDb()),clock(at)); }
    private SqliteRewardRepository repo() { return new SqliteRewardRepository(marketingDb(),clock(T.plusSeconds(1))); }
    private PersistentRewardFulfillment fulfillment(Instant at) { return new PersistentRewardFulfillment(repo(),core(at)); }
    private PersistentCampaignAdministration admin(Instant at) {
        return new PersistentCampaignAdministration(new SqliteCampaignRepository(marketingDb()),(s,id,a)->true,
                clock(at),Set.of(SCHEMA.eventType()),List.of(SCHEMA));
    }
    private CampaignConfig config(String id,long units,Long budget) {
        var settings=new RewardSettings("gift",new SourceRef("marketing","campaign",id),UsageScope.only(List.of("video")),
                null,Duration.ofDays(30),null,0);
        return new CampaignConfig(SCHEMA.eventType(),units,2,T,T.plusSeconds(3600),null,null,List.of(),
                null,null,settings,budget);
    }
    private void publish(String id,long units,Long budget) {
        admin(T).createDraft(id,config(id,units,budget),"ops","draft");
        admin(T).publish(id,1,"ops","publish");
    }
    private void open(String account,String beneficiary) {
        new AccountService(new SqliteGrantStore(coreDb()),clock(T)).open(new AccountLifecycle.Open("provision","open:"+account,
                account,new OwnerRef("person",beneficiary),2,new SourceRef("provision","account",account)));
    }
    private RewardIntakeResult receive(String msg,String fact,String beneficiary,String account) {
        var at=T.plusSeconds(1);
        return new PersistentRewardIntake(new BusinessEventValidator((s,e)->true,clock(at),List.of(SCHEMA)),repo())
                .receive("trusted",new EventSubmission(msg,"registration",fact,SCHEMA.eventType(),1,T,
                        "subject",beneficiary,account,Map.of()),2);
    }
    private BusinessEvent.FactIdentity fact(String id) { return new BusinessEvent.FactIdentity("registration",id); }
    private long rows(String table) throws Exception {
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+marketingDb());var s=c.createStatement();
             var r=s.executeQuery("SELECT COUNT(*) FROM "+table)) {
            assertTrue(r.next());
            return r.getLong(1);
        }
    }

    @Test void realGrantAndReopenReplaySaveOriginalReceiptAndOneBatch() throws Exception {
        open("account","b");
        publish("a",100,100L);
        var selected=receive("m","f","b","account").selections().getFirst();
        assertEquals(PENDING,selected.state());
        assertEquals(new Quantity(0,2),core(T).balance("account"));
        var first=fulfillment(T.plusSeconds(2)).fulfill(fact("f"),"a");
        assertEquals(PersistentRewardFulfillment.requestFor(selected.plan()),first.request());
        assertEquals(List.of(selected.plan().item()),first.request().items());
        assertEquals(new Quantity(100,2),core(T.plusSeconds(2)).balance("account"));
        assertEquals(first,fulfillment(T.plusSeconds(3)).fulfill(fact("f"),"a"));
        assertEquals(SUCCEEDED,receive("alias","f","b","account").selections().getFirst().state());
        assertEquals(1,ledger(T.plusSeconds(3)).page(new Ledger.Filter("account")).transactions().size());
        assertEquals(Ledger.Status.PASS,ledger(T.plusSeconds(3)).audit("account").status());
        assertEquals(1,rows("marketing_reward_completion"));
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+marketingDb());var s=c.createStatement();
             var r=s.executeQuery("SELECT grant_id,batch_id FROM marketing_reward_completion")) {
            assertTrue(r.next());
            assertEquals(first.id(),r.getString(1));
            assertEquals(first.batches().getFirst().id(),r.getString(2));
        }
    }

    @Test void changedCampaignAndPauseDoNotChangePreviouslyFrozenRequest() {
        open("account","b");
        publish("a",100,1000L);
        var selected=receive("m","f","b","account").selections().getFirst();
        var edit=admin(T.plusSeconds(2));
        edit.saveDraft("a",config("a",250,1000L),2,"ops","change");
        edit.publish("a",3,"ops","publish");
        edit.pause("a",4,"ops","pause");
        var first=fulfillment(T.plusSeconds(3)).fulfill(fact("f"),"a");
        assertEquals(selected.plan().item(),first.request().items().getFirst());
        assertEquals(100,first.batches().getFirst().originalQuantity().units());
        assertEquals(T.plus(Duration.ofDays(30)),first.windows().getFirst().intent().expiresAt());
        assertEquals(first,fulfillment(T.plusSeconds(4)).fulfill(fact("f"),"a"));
    }

    @Test void missingRejectedOrFinalSelectionNeverCallsCore() {
        open("account","b");
        publish("a",100,0L);
        publish("b",100,100L);
        receive("m","f","b","account");
        repo().recordTrustedOutcome(fact("f"),"b",SqliteRewardRepository.TrustedOutcome.CONFIRMED_TERMINATED_UNGRANTED);
        var service=fulfillment(T.plusSeconds(2));
        assertEquals("REWARD_NOT_EXECUTABLE",assertThrows(EventException.class,()->service.fulfill(fact("f"),"a")).code());
        assertEquals("REWARD_NOT_EXECUTABLE",assertThrows(EventException.class,()->service.fulfill(fact("f"),"b")).code());
        assertEquals("REWARD_SELECTION_NOT_FOUND",assertThrows(EventException.class,()->service.fulfill(fact("missing"),"b")).code());
        assertEquals(0,core(T.plusSeconds(2)).assets("account").size());
    }

    @Test void missingAccountRemainsUnknownWithoutImplicitProvisionOrBlindSecondAttempt() {
        publish("a",100,100L);
        receive("m","f","b","missing");
        assertEquals("ACCOUNT_NOT_FOUND",assertThrows(DomainException.class,()->fulfillment(T.plusSeconds(2)).fulfill(fact("f"),"a")).code());
        assertEquals(UNKNOWN,receive("m","f","b","missing").selections().getFirst().state());
        assertEquals("REWARD_OUTCOME_UNKNOWN",assertThrows(EventException.class,()->fulfillment(T.plusSeconds(3)).fulfill(fact("f"),"a")).code());
        assertEquals("ACCOUNT_NOT_FOUND",assertThrows(DomainException.class,()->core(T).balance("missing")).code());
        assertEquals(BUDGET_INSUFFICIENT,receive("other","other","other","other").selections().getFirst().state());
    }

    @Test void separateBeneficiariesAndStackedCampaignsHaveSeparateRequests() {
        open("a1","u1");
        open("a2","u2");
        publish("c1",100,1000L);
        publish("c2",200,1000L);
        receive("m1","f1","u1","a1");
        receive("m2","f2","u2","a2");
        var service=fulfillment(T.plusSeconds(2));
        var first=service.fulfill(fact("f1"),"c1");
        var second=service.fulfill(fact("f1"),"c2");
        var third=service.fulfill(fact("f2"),"c1");
        assertEquals(3,Set.of(first.requestId(),second.requestId(),third.requestId()).size());
        assertEquals(new Quantity(300,2),core(T.plusSeconds(2)).balance("a1"));
        assertEquals(new Quantity(100,2),core(T.plusSeconds(2)).balance("a2"));
        assertEquals(first,service.fulfill(fact("f1"),"c1"));
    }

    @Test void failedClaimWritePreventsCoreCall() throws Exception {
        open("account","b");
        publish("a",100,100L);
        receive("m","f","b","account");
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+marketingDb());var s=c.createStatement()) {
            s.executeUpdate("CREATE TRIGGER fail_claim BEFORE UPDATE OF state ON marketing_reward_selection WHEN NEW.state='UNKNOWN' BEGIN SELECT RAISE(ABORT,'injected'); END");
        }
        assertEquals("EVENT_STORAGE_FAILURE",assertThrows(EventException.class,()->fulfillment(T.plusSeconds(2)).fulfill(fact("f"),"a")).code());
        assertEquals(PENDING,receive("m","f","b","account").selections().getFirst().state());
        assertTrue(core(T.plusSeconds(2)).assets("account").isEmpty());
    }

    @Test void stableRequestIdentityIgnoresRevisionAndSeparatesAmbiguousParts() {
        var item=new GrantItem("gift",new SourceRef("marketing","campaign","c"),new Quantity(100,2));
        var first=new RewardPlanner.Plan(new BusinessEvent.FactIdentity("d","x:y"),"b","a","c",1,item);
        var revision=new RewardPlanner.Plan(first.fact(),"b","a","c",2,item);
        var other=new RewardPlanner.Plan(new BusinessEvent.FactIdentity("d:x","y"),"b","a","c",1,item);
        assertEquals(PersistentRewardFulfillment.requestFor(first),PersistentRewardFulfillment.requestFor(revision));
        assertNotEquals(PersistentRewardFulfillment.requestFor(first).requestId(),PersistentRewardFulfillment.requestFor(other).requestId());
    }
    @Test void failedCompletionWriteLeavesRealCoreGrantAndUnknownOccupation() throws Exception {
        open("account","b");
        publish("a",100,100L);
        var plan=receive("m","f","b","account").selections().getFirst().plan();
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+marketingDb());var s=c.createStatement()) {
            s.executeUpdate("CREATE TRIGGER fail_success BEFORE UPDATE OF state ON marketing_reward_selection WHEN NEW.state='SUCCEEDED' BEGIN SELECT RAISE(ABORT,'injected'); END");
        }
        assertEquals("EVENT_STORAGE_FAILURE",assertThrows(EventException.class,()->fulfillment(T.plusSeconds(2)).fulfill(fact("f"),"a")).code());
        var request=PersistentRewardFulfillment.requestFor(plan);
        assertEquals(request,core(T.plusSeconds(3)).findGrant(request.caller(),request.requestId()).orElseThrow().request());
        assertEquals(new Quantity(100,2),core(T.plusSeconds(3)).balance("account"));
        assertEquals(UNKNOWN,receive("alias","f","b","account").selections().getFirst().state());
        assertEquals(0,rows("marketing_reward_completion"));
        assertEquals("REWARD_OUTCOME_UNKNOWN",assertThrows(EventException.class,()->fulfillment(T.plusSeconds(3)).fulfill(fact("f"),"a")).code());
        assertEquals(1,core(T.plusSeconds(3)).assets("account").size());
    }

    @Test void recoverCommittedCoreAfterMarketingWriteFailureAndReopen() throws Exception {
        open("account","b");
        publish("a",100,100L);
        var plan=receive("m","f","b","account").selections().getFirst().plan();
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+marketingDb());var s=c.createStatement()) {
            s.executeUpdate("CREATE TRIGGER fail_success_recovery BEFORE UPDATE OF state ON marketing_reward_selection WHEN NEW.state='SUCCEEDED' BEGIN SELECT RAISE(ABORT,'injected'); END");
        }
        assertEquals("EVENT_STORAGE_FAILURE",assertThrows(EventException.class,()->fulfillment(T.plusSeconds(2)).fulfill(fact("f"),"a")).code());
        var request=PersistentRewardFulfillment.requestFor(plan);
        var original=core(T.plusSeconds(3)).findGrant(request.caller(),request.requestId()).orElseThrow();
        assertEquals(UNKNOWN,receive("alias","f","b","account").selections().getFirst().state());
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+marketingDb());var s=c.createStatement()) {
            s.executeUpdate("DROP TRIGGER fail_success_recovery");
        }
        // The original receipt must remain recoverable even after the original deadline.
        var after=T.plus(Duration.ofDays(31));
        assertEquals(original,fulfillment(after).recover(fact("f"),"a"));
        assertEquals(original,fulfillment(after).recover(fact("f"),"a"));
        assertEquals(original,fulfillment(after).fulfill(fact("f"),"a"));
        assertEquals(SUCCEEDED,receive("m","f","b","account").selections().getFirst().state());
        assertEquals(1,rows("marketing_reward_completion"));
        assertEquals(1,ledger(after).page(new Ledger.Filter("account")).transactions().size());
        assertEquals(Ledger.Status.PASS,ledger(after).audit("account").status());
    }

    @Test void recoverMissingCoreReceiptByExactOriginalRequestAfterAccountProvision() {
        publish("a",100,100L);
        var plan=receive("m","f","b","account").selections().getFirst().plan();
        var request=PersistentRewardFulfillment.requestFor(plan);
        assertEquals("ACCOUNT_NOT_FOUND",assertThrows(DomainException.class,()->fulfillment(T.plusSeconds(2)).fulfill(fact("f"),"a")).code());
        assertEquals("ACCOUNT_NOT_FOUND",assertThrows(DomainException.class,()->fulfillment(T.plusSeconds(3)).recover(fact("f"),"a")).code());
        assertTrue(core(T).findGrant(request.caller(),request.requestId()).isEmpty());
        assertEquals(UNKNOWN,receive("m","f","b","account").selections().getFirst().state());
        assertEquals(BUDGET_INSUFFICIENT,receive("other","other","other","other").selections().getFirst().state());
        open("account","b");
        var recovered=fulfillment(T.plusSeconds(4)).recover(fact("f"),"a");
        assertEquals(request,recovered.request());
        assertEquals(recovered,fulfillment(T.plusSeconds(5)).recover(fact("f"),"a"));
        assertEquals(new Quantity(100,2),core(T.plusSeconds(5)).balance("account"));
        assertEquals(SUCCEEDED,receive("m","f","b","account").selections().getFirst().state());
    }

    @Test void concurrentRecoverersOfClaimWithoutCoreGrantShareOneRealReceipt() throws Exception {
        open("account","b");
        publish("a",100,100L);
        var plan=receive("m","f","b","account").selections().getFirst().plan();
        repo().begin(fact("f"),"a"); // crash after claim and before core call
        var request=PersistentRewardFulfillment.requestFor(plan);
        assertTrue(core(T).findGrant(request.caller(),request.requestId()).isEmpty());
        var services=new ArrayList<PersistentRewardFulfillment>();
        for (int i=0;i<6;i++) {
            services.add(fulfillment(T.plusSeconds(3)));
        }
        var ready=new java.util.concurrent.CountDownLatch(services.size());
        var start=new java.util.concurrent.CountDownLatch(1);
        var results=new ArrayList<GrantReceipt>();
        try (var pool=java.util.concurrent.Executors.newFixedThreadPool(services.size())) {
            var futures=new ArrayList<java.util.concurrent.Future<GrantReceipt>>();
            for (var service:services) {
                futures.add(pool.submit(()->{
                    ready.countDown();
                    if (!start.await(10,java.util.concurrent.TimeUnit.SECONDS)) {
                        throw new IllegalStateException("start timeout");
                    }
                    return service.recover(fact("f"),"a");
                }));
            }
            try {
                assertTrue(ready.await(10,java.util.concurrent.TimeUnit.SECONDS));
            } finally {
                start.countDown();
            }
            for (var f:futures) {
                results.add(f.get(20,java.util.concurrent.TimeUnit.SECONDS));
            }
        }
        assertEquals(1,new HashSet<>(results).size());
        assertEquals(request,results.getFirst().request());
        assertEquals(1,rows("marketing_reward_completion"));
        assertEquals(1,ledger(T.plusSeconds(3)).page(new Ledger.Filter("account")).transactions().size());
        assertEquals(new Quantity(100,2),core(T.plusSeconds(3)).balance("account"));
    }

    @Test void conflictingCoreReceiptCannotBeAcceptedOrOverwritten() throws Exception {
        open("account","b");
        publish("a",100,100L);
        var plan=receive("m","f","b","account").selections().getFirst().plan();
        repo().begin(fact("f"),"a");
        var request=PersistentRewardFulfillment.requestFor(plan);
        var wrong=new GrantRequest(request.caller(),request.requestId(),request.accountId(),
                List.of(new GrantItem("gift",new SourceRef("other","fault","x"),new Quantity(99,2))));
        var prior=core(T.plusSeconds(2)).grant(wrong);
        assertEquals("REWARD_RECEIPT_MISMATCH",assertThrows(EventException.class,()->fulfillment(T.plusSeconds(3)).recover(fact("f"),"a")).code());
        assertEquals(prior,core(T).findGrant(request.caller(),request.requestId()).orElseThrow());
        assertEquals(UNKNOWN,receive("m","f","b","account").selections().getFirst().state());
        assertEquals(0,rows("marketing_reward_completion"));
        assertEquals(1,ledger(T.plusSeconds(3)).page(new Ledger.Filter("account")).transactions().size());
    }

    @Test void expiredUnknownWithoutReceiptDoesNotExtendOrRelease() throws Exception {
        open("account","b");
        publish("a",100,100L);
        var plan=receive("m","f","b","account").selections().getFirst().plan();
        repo().begin(fact("f"),"a");
        var after=T.plus(Duration.ofDays(31));
        assertEquals("INVALID_VALIDITY",assertThrows(DomainException.class,()->fulfillment(after).recover(fact("f"),"a")).code());
        assertEquals(UNKNOWN,receive("alias","f","b","account").selections().getFirst().state());
        assertEquals(BUDGET_INSUFFICIENT,receive("other","other","other","other").selections().getFirst().state());
        var request=PersistentRewardFulfillment.requestFor(plan);
        assertTrue(core(after).findGrant(request.caller(),request.requestId()).isEmpty());
        assertEquals(0,rows("marketing_reward_completion"));
        assertTrue(core(after).assets("account").isEmpty());
    }

    @Test void recoveryCannotStartUnclaimedOrRejectedOrTerminatedReward() {
        open("account","b");
        publish("a",100,100L);
        publish("b",100,0L);
        publish("c",100,100L);
        receive("m","f","b","account");
        repo().recordTrustedOutcome(fact("f"),"c",SqliteRewardRepository.TrustedOutcome.CONFIRMED_TERMINATED_UNGRANTED);
        var service=fulfillment(T.plusSeconds(2));
        for (var id:List.of("a","b","c")) {
            assertEquals("REWARD_NOT_EXECUTABLE",assertThrows(EventException.class,()->service.recover(fact("f"),id)).code());
        }
        assertEquals("REWARD_SELECTION_NOT_FOUND",assertThrows(EventException.class,()->service.recover(fact("missing"),"a")).code());
        assertTrue(core(T.plusSeconds(2)).assets("account").isEmpty());
        assertEquals(PENDING,receive("m","f","b","account").selections().getFirst().state());
    }

    private PersistentRewardFulfillment terminationAt(Instant at) {
        return new PersistentRewardFulfillment(new SqliteRewardRepository(marketingDb(),clock(at)),core(at));
    }

    @Test void expiredUnclaimedRewardIsFencedAndReleasesOccupationExactlyOnce() {
        open("account","b");
        publish("a",100,100L);
        receive("m","f","b","account");
        var expiry=T.plus(Duration.ofDays(30));
        assertEquals("REWARD_NOT_EXPIRED",assertThrows(EventException.class,()->terminationAt(expiry.minusSeconds(1)).terminateExpired(fact("f"),"a")).code());
        assertEquals(PENDING,receive("m","f","b","account").selections().getFirst().state());
        assertEquals(FAILED_FINAL,terminationAt(expiry).terminateExpired(fact("f"),"a"));
        assertEquals(FAILED_FINAL,terminationAt(expiry.plusSeconds(1)).terminateExpired(fact("f"),"a"));
        assertEquals(FAILED_FINAL,receive("alias","f","b","account").selections().getFirst().state());
        assertEquals("REWARD_NOT_EXECUTABLE",assertThrows(EventException.class,()->fulfillment(T.plusSeconds(2)).fulfill(fact("f"),"a")).code());
        assertEquals("REWARD_NOT_EXECUTABLE",assertThrows(EventException.class,()->fulfillment(T.plusSeconds(2)).recover(fact("f"),"a")).code());
        assertTrue(core(expiry).assets("account").isEmpty());
        assertEquals(PENDING,receive("next","next","other","other").selections().getFirst().state());
        assertEquals(BUDGET_INSUFFICIENT,receive("over","over","extra","extra").selections().getFirst().state());
    }

    @Test void returnedFailedAttemptCanTerminateAfterExpiryButCannotLaterSubmit() {
        publish("a",100,100L);
        var plan=receive("m","f","b","account").selections().getFirst().plan();
        assertEquals("ACCOUNT_NOT_FOUND",assertThrows(DomainException.class,()->fulfillment(T.plusSeconds(2)).fulfill(fact("f"),"a")).code());
        assertEquals(UNKNOWN,receive("m","f","b","account").selections().getFirst().state());
        var expiry=T.plus(Duration.ofDays(30));
        assertEquals(FAILED_FINAL,terminationAt(expiry).terminateExpired(fact("f"),"a"));
        open("account","b");
        // Even an executor with an older clock cannot submit a fenced reward.
        assertEquals("REWARD_NOT_EXECUTABLE",assertThrows(EventException.class,()->fulfillment(T.plusSeconds(3)).recover(fact("f"),"a")).code());
        var request=PersistentRewardFulfillment.requestFor(plan);
        assertTrue(core(expiry).findGrant(request.caller(),request.requestId()).isEmpty());
        assertEquals(PENDING,receive("next","next","other","other").selections().getFirst().state());
    }

    @Test void possibleLateSubmissionBlocksTerminationEvenWithMissingCoreReceipt() {
        open("account","b");
        publish("a",100,100L);
        var plan=receive("m","f","b","account").selections().getFirst().plan();
        repo().begin(fact("f"),"a"); // a claimed attempt may still issue a grant; no proof of return
        var expiry=T.plus(Duration.ofDays(30));
        var request=PersistentRewardFulfillment.requestFor(plan);
        assertTrue(core(expiry).findGrant(request.caller(),request.requestId()).isEmpty());
        assertEquals("REWARD_EXECUTION_IN_PROGRESS",assertThrows(EventException.class,()->terminationAt(expiry).terminateExpired(fact("f"),"a")).code());
        assertEquals(UNKNOWN,receive("m","f","b","account").selections().getFirst().state());
        assertEquals(BUDGET_INSUFFICIENT,receive("next","next","other","other").selections().getFirst().state());
        // Simulate a late completion from the original executor using the original request.
        var late=core(T.plusSeconds(3)).grant(request);
        assertEquals(late,fulfillment(expiry).recover(fact("f"),"a"));
        assertEquals(SUCCEEDED,terminationAt(expiry).terminateExpired(fact("f"),"a"));
        assertEquals(1,core(expiry).assets("account").size());
    }

    @Test void expiryFindsPreviouslyCommittedCoreAndNeverReleasesSuccessfulReward() throws Exception {
        open("account","b");
        publish("a",100,100L);
        var plan=receive("m","f","b","account").selections().getFirst().plan();
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+marketingDb());var s=c.createStatement()) {
            s.executeUpdate("CREATE TRIGGER fail_termination_recovery BEFORE UPDATE OF state ON marketing_reward_selection WHEN NEW.state='SUCCEEDED' BEGIN SELECT RAISE(ABORT,'injected'); END");
        }
        assertEquals("EVENT_STORAGE_FAILURE",assertThrows(EventException.class,()->fulfillment(T.plusSeconds(2)).fulfill(fact("f"),"a")).code());
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+marketingDb());var s=c.createStatement()) {
            s.executeUpdate("DROP TRIGGER fail_termination_recovery");
        }
        var expiry=T.plus(Duration.ofDays(30));
        var request=PersistentRewardFulfillment.requestFor(plan);
        var original=core(expiry).findGrant(request.caller(),request.requestId()).orElseThrow();
        assertEquals(SUCCEEDED,terminationAt(expiry).terminateExpired(fact("f"),"a"));
        assertEquals(original,fulfillment(expiry).recover(fact("f"),"a"));
        assertEquals(1,rows("marketing_reward_completion"));
        assertEquals(BUDGET_INSUFFICIENT,receive("next","next","other","other").selections().getFirst().state());
    }

    @Test void legacyUnknownWithoutTrackedAttemptCannotBeAssumedSafe() {
        publish("a",100,100L);
        receive("m","f","b","account");
        // An UNKNOWN created by the pre-B2 path contains no tracked proof.
        repo().recordTrustedOutcome(fact("f"),"a",SqliteRewardRepository.TrustedOutcome.UNKNOWN);
        var expiry=T.plus(Duration.ofDays(30));
        assertEquals("REWARD_TERMINATION_UNPROVEN",assertThrows(EventException.class,()->terminationAt(expiry).terminateExpired(fact("f"),"a")).code());
        assertEquals("ACCOUNT_NOT_FOUND",assertThrows(DomainException.class,()->fulfillment(T.plusSeconds(3)).recover(fact("f"),"a")).code());
        assertEquals("REWARD_TERMINATION_UNPROVEN",assertThrows(EventException.class,()->terminationAt(expiry).terminateExpired(fact("f"),"a")).code());
        assertEquals(UNKNOWN,receive("m","f","b","account").selections().getFirst().state());
    }

    @Test void terminationAndClaimRaceCannotReleaseRewardWithAnActiveAttempt() throws Exception {
        open("account","b");
        publish("a",100,100L);
        receive("m","f","b","account");
        var expiry=T.plus(Duration.ofDays(30));
        var start=new java.util.concurrent.CountDownLatch(1);
        var claimant=repo();
        var terminator=terminationAt(expiry);
        try (var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var claim=pool.submit(()->{
                start.await();
                try {
                    claimant.begin(fact("f"),"a");
                    return "CLAIMED";
                } catch (EventException ex) {
                    return ex.code();
                }
            });
            var terminate=pool.submit(()->{
                start.await();
                try {
                    return terminator.terminateExpired(fact("f"),"a").name();
                } catch (EventException ex) {
                    return ex.code();
                }
            });
            start.countDown();
            var first=claim.get(20,java.util.concurrent.TimeUnit.SECONDS);
            var second=terminate.get(20,java.util.concurrent.TimeUnit.SECONDS);
            if (first.equals("CLAIMED")) {
                assertEquals("REWARD_EXECUTION_IN_PROGRESS",second);
                assertEquals(UNKNOWN,receive("m","f","b","account").selections().getFirst().state());
            } else {
                assertTrue(Set.of("REWARD_TERMINATION_FENCED","REWARD_NOT_EXECUTABLE").contains(first));
                assertEquals("FAILED_FINAL",second);
                assertEquals(FAILED_FINAL,receive("m","f","b","account").selections().getFirst().state());
            }
        }
        assertTrue(core(expiry).assets("account").isEmpty());
    }

    @Test void crashAfterDurableFenceCanResumeTerminationWithoutReopeningSubmission() {
        open("account","b");
        publish("a",100,100L);
        receive("m","f","b","account");
        var expiry=T.plus(Duration.ofDays(30));
        var fenced=new SqliteRewardRepository(marketingDb(),clock(expiry)).fenceExpired(fact("f"),"a");
        assertEquals(UNKNOWN,fenced.state());
        // Crash after fence commit, before the core query.
        assertEquals("REWARD_TERMINATION_FENCED",assertThrows(EventException.class,()->fulfillment(T.plusSeconds(2)).recover(fact("f"),"a")).code());
        assertEquals("REWARD_TERMINATION_FENCED",assertThrows(EventException.class,()->fulfillment(T.plusSeconds(2)).fulfill(fact("f"),"a")).code());
        assertEquals("REWARD_OUTCOME_CONFLICT",assertThrows(EventException.class,()->repo().recordTrustedOutcome(fact("f"),"a",
                SqliteRewardRepository.TrustedOutcome.CONFIRMED_TERMINATED_UNGRANTED)).code());
        assertEquals(FAILED_FINAL,terminationAt(expiry).terminateExpired(fact("f"),"a"));
        assertTrue(core(expiry).assets("account").isEmpty());
    }

    @Test void repeatedAttemptEndCannotClearAnotherExecutionMarker() {
        publish("a",100,100L);
        receive("m","f","b","account");
        var first=repo().begin(fact("f"),"a");
        var second=repo().resume(fact("f"),"a");
        assertNotEquals(first.attemptId(),second.attemptId());
        repo().endAttempt(fact("f"),"a",first.attemptId());
        repo().endAttempt(fact("f"),"a",first.attemptId());
        var expiry=T.plus(Duration.ofDays(30));
        assertEquals("REWARD_EXECUTION_IN_PROGRESS",assertThrows(EventException.class,()->terminationAt(expiry).terminateExpired(fact("f"),"a")).code());
        repo().endAttempt(fact("f"),"a",second.attemptId());
        assertEquals(FAILED_FINAL,terminationAt(expiry).terminateExpired(fact("f"),"a"));
    }

    @Test void restrictedAccountRemainsUnchangedUntilExplicitCoreRestore() {
        open("account","b");
        open("other","b");
        publish("a",100,100L);
        var accounts=new AccountService(new SqliteGrantStore(coreDb()),clock(T.plusSeconds(1)));
        var source=new SourceRef("ops","account","account");
        accounts.transition(new AccountLifecycle.Transition("ops","restrict","account",AccountAction.RESTRICT,0,source,"test restriction"));
        receive("m","f","b","account");
        assertEquals("ACCOUNT_RESTRICTED",assertThrows(DomainException.class,()->fulfillment(T.plusSeconds(2)).fulfill(fact("f"),"a")).code());
        assertEquals(UNKNOWN,receive("m","f","b","account").selections().getFirst().state());
        assertEquals("ACCOUNT_RESTRICTED",assertThrows(DomainException.class,()->fulfillment(T.plusSeconds(3)).recover(fact("f"),"a")).code());
        assertEquals(AccountStatus.RESTRICTED,accounts.account("account").account().status());
        assertTrue(core(T.plusSeconds(3)).assets("account").isEmpty());
        assertTrue(core(T.plusSeconds(3)).assets("other").isEmpty());
        accounts.transition(new AccountLifecycle.Transition("ops","restore","account",AccountAction.RESTORE,1,source,"approved restore"));
        var recovered=fulfillment(T.plusSeconds(4)).recover(fact("f"),"a");
        assertEquals("account",recovered.accountId());
        assertEquals(new Quantity(100,2),core(T.plusSeconds(4)).balance("account"));
        assertEquals(new Quantity(0,2),core(T.plusSeconds(4)).balance("other"));
    }

    @Test void intakeRollbackLeavesNoExecutableSelectionAndNoCoreGrant() throws Exception {
        open("account","b");
        publish("a",100,100L);
        repo();
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+marketingDb());var s=c.createStatement()) {
            s.executeUpdate("CREATE TRIGGER fail_c_intake BEFORE INSERT ON marketing_reward_selection BEGIN SELECT RAISE(ABORT,'injected'); END");
        }
        assertEquals("EVENT_STORAGE_FAILURE",assertThrows(EventException.class,()->receive("m","f","b","account")).code());
        assertEquals("REWARD_SELECTION_NOT_FOUND",assertThrows(EventException.class,()->fulfillment(T.plusSeconds(2)).fulfill(fact("f"),"a")).code());
        assertTrue(core(T.plusSeconds(2)).assets("account").isEmpty());
        assertEquals(0,rows("marketing_reward_selection"));
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+marketingDb());var s=c.createStatement()) {
            s.executeUpdate("DROP TRIGGER fail_c_intake");
        }
        assertEquals(EventReceiptResult.Disposition.RECEIVED,receive("m","f","b","account").qualification().disposition());
        var receipt=fulfillment(T.plusSeconds(2)).fulfill(fact("f"),"a");
        assertEquals(receipt,fulfillment(T.plusSeconds(3)).fulfill(fact("f"),"a"));
        assertEquals(1,ledger(T.plusSeconds(3)).page(new Ledger.Filter("account")).transactions().size());
    }


    private PersistentRewardCorrection correction() {
        var at=T.plusSeconds(1);
        return new PersistentRewardCorrection(new BusinessEventValidator((s,e)->s.equals("trusted"),clock(at),
                List.of(PersistentRewardCorrection.SCHEMA)),repo(),core(at));
    }

    private EventReceiptResult correct(String source,String message,String correctionId,String original,String beneficiary,String account) {
        var schema=PersistentRewardCorrection.SCHEMA;
        return correction().receive(source,new EventSubmission(message,schema.factDomain(),correctionId,schema.eventType(),1,T,
                "subject",beneficiary,account,Map.of("originalDomain","registration","originalFact",original,"campaign","a")));
    }

    @Test void correctionBeforeOriginalBlocksOnlyTargetAndPersistsAcrossReopen() {
        open("account","b");
        publish("a",100,100L);
        publish("b",200,200L);
        assertEquals(EventReceiptResult.Disposition.RECEIVED,correct("trusted","c","c","f","b","account").disposition());
        var selections=receive("m","f","b","account").selections();
        assertEquals(List.of(FAILED_FINAL,PENDING),selections.stream().map(RewardIntakeResult.Selection::state).toList());
        assertEquals("REWARD_CORRECTED",assertThrows(EventException.class,()->fulfillment(T.plusSeconds(2)).fulfill(fact("f"),"a")).code());
        assertEquals(200,fulfillment(T.plusSeconds(2)).fulfill(fact("f"),"b").batches().getFirst().originalQuantity().units());
        assertEquals(PENDING,receive("other","other","other","other").selections().getFirst().state());
    }

    @Test void correctionBlocksPendingExecutionAndReleasesOnlyAfterAuthoritativeLookup() {
        open("account","b");
        publish("a",100,100L);
        receive("m","f","b","account");
        correct("trusted","c","c","f","b","account");
        assertEquals("REWARD_CORRECTED",assertThrows(EventException.class,()->fulfillment(T.plusSeconds(2)).fulfill(fact("f"),"a")).code());
        assertEquals(FAILED_FINAL,correction().reconcile(fact("f"),"a"));
        assertEquals(FAILED_FINAL,correction().reconcile(fact("f"),"a"));
        assertEquals(FAILED_FINAL,receive("m","f","b","account").selections().getFirst().state());
        assertTrue(core(T.plusSeconds(2)).assets("account").isEmpty());
        assertEquals(PENDING,receive("other","other","other","other").selections().getFirst().state());
    }

    @Test void correctionFindsCommittedGrantAndNeverReleasesSuccessfulOccupation() {
        open("account","b");
        publish("a",100,100L);
        var plan=receive("m","f","b","account").selections().getFirst().plan();
        var work=repo().begin(fact("f"),"a");
        var original=core(T.plusSeconds(1)).grant(PersistentRewardFulfillment.requestFor(plan));
        repo().endAttempt(fact("f"),"a",work.attemptId());
        correct("trusted","c","c","f","b","account");
        assertEquals("REWARD_CORRECTED",assertThrows(EventException.class,()->fulfillment(T.plusSeconds(2)).recover(fact("f"),"a")).code());
        assertEquals(SUCCEEDED,correction().reconcile(fact("f"),"a"));
        assertEquals(original,fulfillment(T.plusSeconds(2)).recover(fact("f"),"a"));
        assertEquals(BUDGET_INSUFFICIENT,receive("other","other","other","other").selections().getFirst().state());
        assertEquals(100,core(T.plusSeconds(2)).balance("account").units());
    }

    @Test void correctionWithLiveAttemptCannotReleaseOrStartAnotherAttempt() {
        open("account","b");
        publish("a",100,100L);
        receive("m","f","b","account");
        var work=repo().begin(fact("f"),"a");
        correct("trusted","c","c","f","b","account");
        assertEquals("REWARD_EXECUTION_IN_PROGRESS",assertThrows(EventException.class,()->correction().reconcile(fact("f"),"a")).code());
        assertEquals("REWARD_CORRECTED",assertThrows(EventException.class,()->fulfillment(T.plusSeconds(2)).recover(fact("f"),"a")).code());
        assertEquals(UNKNOWN,receive("m","f","b","account").selections().getFirst().state());
        repo().endAttempt(fact("f"),"a",work.attemptId());
        assertEquals(FAILED_FINAL,correction().reconcile(fact("f"),"a"));
    }

    @Test void untrustedMismatchAndConflictCannotCancelAnotherReward() {
        open("account","b");
        publish("a",100,100L);
        receive("m","f","b","account");
        assertEquals("UNTRUSTED_EVENT",assertThrows(EventException.class,()->correct("outsider","c","c","f","b","account")).code());
        assertEquals("CORRECTION_ORIGINAL_MISMATCH",assertThrows(EventException.class,()->correct("trusted","c","c","f","other","account")).code());
        assertEquals("CORRECTION_NOT_FOUND",assertThrows(EventException.class,()->correction().reconcile(fact("f"),"a")).code());
        assertEquals(EventReceiptResult.Disposition.RECEIVED,correct("trusted","c","c","f","b","account").disposition());
        assertEquals(EventReceiptResult.Disposition.MESSAGE_REPLAY,correct("trusted","c","c","f","b","account").disposition());
        assertEquals(EventReceiptResult.Disposition.FACT_REPLAY,correct("trusted","alias","c","f","b","account").disposition());
        assertEquals("FACT_CONFLICT",assertThrows(EventException.class,()->correct("trusted","different","c","other","b","account")).code());
    }

    @Test void correctionLookupFindsCoreCommitEvenWhenOriginalAttemptMarkerSurvives() {
        open("account","b");
        publish("a",100,100L);
        receive("m","f","b","account");
        var work=repo().begin(fact("f"),"a");
        var grant=core(T.plusSeconds(1)).grant(PersistentRewardFulfillment.requestFor(work.plan()));
        correct("trusted","c","c","f","b","account");
        assertEquals(SUCCEEDED,correction().reconcile(fact("f"),"a"));
        assertEquals(grant,fulfillment(T.plusSeconds(2)).recover(fact("f"),"a"));
        assertEquals(100,core(T.plusSeconds(2)).balance("account").units());
        assertEquals(BUDGET_INSUFFICIENT,receive("next","next","other","other").selections().getFirst().state());
    }

    @Test void correctionDoesNotTreatLegacyUnknownAsEmptyProof() {
        open("account","b");
        publish("a",100,100L);
        receive("m","f","b","account");
        repo().recordTrustedOutcome(fact("f"),"a",SqliteRewardRepository.TrustedOutcome.UNKNOWN);
        correct("trusted","c","c","f","b","account");
        assertEquals("REWARD_TERMINATION_UNPROVEN",assertThrows(EventException.class,()->correction().reconcile(fact("f"),"a")).code());
        assertEquals("REWARD_CORRECTED",assertThrows(EventException.class,()->fulfillment(T.plusSeconds(2)).recover(fact("f"),"a")).code());
        assertEquals(UNKNOWN,receive("m","f","b","account").selections().getFirst().state());
        assertEquals(BUDGET_INSUFFICIENT,receive("next","next","other","other").selections().getFirst().state());
    }

    @Test void correctionReceiptAndAssociationRollbackTogether() throws Exception {
        open("account","b");
        publish("a",100,100L);
        repo();
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+marketingDb());var s=c.createStatement()) {
            s.executeUpdate("CREATE TRIGGER fail_correction BEFORE INSERT ON marketing_reward_correction BEGIN SELECT RAISE(ABORT,'injected'); END");
        }
        assertEquals("EVENT_STORAGE_FAILURE",assertThrows(EventException.class,()->correct("trusted","c","c","f","b","account")).code());
        assertEquals(0,rows("marketing_event_fact"));
        assertEquals(0,rows("marketing_event_message"));
        assertEquals(0,rows("marketing_reward_correction"));
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+marketingDb());var s=c.createStatement()) {
            s.executeUpdate("DROP TRIGGER fail_correction");
        }
        assertEquals(EventReceiptResult.Disposition.RECEIVED,correct("trusted","c","c","f","b","account").disposition());
        assertEquals(FAILED_FINAL,receive("m","f","b","account").selections().getFirst().state());
    }

    @Test void earlyCorrectionForDifferentAccountDoesNotBlockOriginal() {
        open("account","b");
        publish("a",100,100L);
        correct("trusted","c","c","f","b","other");
        assertEquals(PENDING,receive("m","f","b","account").selections().getFirst().state());
        assertEquals("CORRECTION_NOT_FOUND",assertThrows(EventException.class,()->correction().reconcile(fact("f"),"a")).code());
        correct("trusted","c2","c2","f","b","account");
        assertEquals(FAILED_FINAL,correction().reconcile(fact("f"),"a"));
    }

    private PersistentRewardCorrection correctionAt(Instant at) {
        return new PersistentRewardCorrection(new BusinessEventValidator((s,e)->s.equals("trusted"),clock(at),
                List.of(PersistentRewardCorrection.SCHEMA)),repo(),core(at));
    }

    private GrantReceipt grantedForCorrection() {
        open("account","b");
        publish("a",100,100L);
        receive("m","f","b","account");
        return fulfillment(T.plusSeconds(2)).fulfill(fact("f"),"a");
    }

    @Test void fullRevocationOnlyOriginalBatchAndPreservesBudget() throws Exception {
        var grant=grantedForCorrection();
        var service=core(T.plusSeconds(3));
        service.grant(new GrantRequest("other","other","account",List.of(new GrantItem("gift",
                new SourceRef("other","grant","other"),new Quantity(70,2),new ValidityIntent(null,null)))));
        correct("trusted","c","c","f","b","account");
        var result=correctionAt(T.plusSeconds(4)).revokeFull(fact("f"),"a");
        assertEquals(RewardRevocationResult.State.REVOKED,result.state());
        assertEquals(new Quantity(100,2),result.requested());
        assertNotNull(result.receiptId());
        assertNull(result.shortfall());
        assertEquals(result,repo().readFullRevocation(fact("f"),"a"));
        assertEquals(new Quantity(70,2),core(T.plusSeconds(4)).balance("account"));
        var original=core(T.plusSeconds(4)).revocable(grant.caller(),grant.accountId(),grant.id()).batches().getFirst();
        assertEquals(new Quantity(100,2),original.revoked());
        assertEquals(grant,fulfillment(T.plusSeconds(5)).recover(fact("f"),"a"));
        assertEquals(BUDGET_INSUFFICIENT,receive("next","next","other","other").selections().getFirst().state());
        correct("trusted","c2","c2","f","b","account");
        assertEquals(result,correctionAt(T.plusSeconds(5)).revokeFull(fact("f"),"a"));
        assertEquals(1,rows("marketing_reward_revocation"));
        assertEquals(3,ledger(T.plusSeconds(5)).page(new Ledger.Filter("account")).transactions().size());
        assertEquals(Ledger.Status.PASS,ledger(T.plusSeconds(5)).audit("account").status());
    }

    @Test void consumedShortfallPersistsExactComponentsWithoutTakingOtherAssets() {
        var grant=grantedForCorrection();
        var service=core(T.plusSeconds(3));
        service.consume(new ConsumptionRequest("usage","use","account",new Quantity(40,2),"video",new SourceRef("usage","job","use")));
        service.grant(new GrantRequest("other","other","account",List.of(new GrantItem("gift",
                new SourceRef("other","grant","other"),new Quantity(120,2),new ValidityIntent(null,null)))));
        correct("trusted","c","c","f","b","account");
        var result=correctionAt(T.plusSeconds(4)).revokeFull(fact("f"),"a");
        assertEquals(RewardRevocationResult.State.WAIT_COORDINATION,result.state());
        assertEquals(new Quantity(100,2),result.shortfall().requested());
        assertEquals(grant.batches().getFirst().id(),result.shortfall().batchId());
        assertEquals(new Quantity(60,2),result.shortfall().current().remaining());
        assertEquals(new Quantity(40,2),result.shortfall().current().consumed());
        assertEquals(new Quantity(0,2),result.shortfall().current().revoked());
        assertEquals(result,repo().readFullRevocation(fact("f"),"a"));
        assertEquals(new Quantity(180,2),core(T.plusSeconds(4)).balance("account"));
        assertEquals(BUDGET_INSUFFICIENT,receive("next","next","other","other").selections().getFirst().state());
    }

    @Test void frozenShortfallNeverReleasesReservationAndExpiredShortfallNeverTakesOtherAssets() {
        var grant=grantedForCorrection();
        var service=core(T.plusSeconds(3));
        service.freeze(new Reservation.Freeze("usage","frozen","account",new Quantity(30,2),"video",
                new SourceRef("usage","job","frozen"),null));
        correct("trusted","c","c","f","b","account");
        var first=correctionAt(T.plusSeconds(4)).revokeFull(fact("f"),"a");
        assertEquals(new Quantity(30,2),first.shortfall().current().frozen());
        assertEquals(new Quantity(70,2),first.shortfall().current().remaining());
        var expired=correctionAt(T.plus(Duration.ofDays(30))).revokeFull(fact("f"),"a");
        assertEquals(RewardRevocationResult.State.WAIT_COORDINATION,expired.state());
        assertEquals(new Quantity(0,2),expired.shortfall().current().remaining());
        assertEquals(new Quantity(0,2),expired.shortfall().current().revoked());
        assertEquals(grant.batches().getFirst().id(),expired.shortfall().batchId());
        assertEquals(expired,repo().readFullRevocation(fact("f"),"a"));
    }

    @Test void fullRevocationRequiresTrustedCorrectionAndActualGrant() {
        grantedForCorrection();
        assertEquals("CORRECTION_NOT_FOUND",assertThrows(EventException.class,()->correctionAt(T.plusSeconds(4))
                .revokeFull(fact("f"),"a")).code());
        assertEquals(new Quantity(100,2),core(T.plusSeconds(4)).balance("account"));
        publish("b",50,50L);
        receive("next","next","b","account");
        correct("trusted","c","c","next","b","account");
        assertEquals("REWARD_NOT_GRANTED",assertThrows(EventException.class,()->correctionAt(T.plusSeconds(4))
                .revokeFull(fact("next"),"a")).code());
    }

    @Test void coreRevocationCommitSurvivesMarketingWriteFailureAndReopen() throws Exception {
        var grant=grantedForCorrection();
        correct("trusted","c","c","f","b","account");
        var plan=receive("m","f","b","account").selections().getFirst().plan();
        var request=PersistentRewardCorrection.fullRequestFor(plan,
                new RewardFulfillmentRepository.Completion(grant.id(),grant.batches().getFirst().id()));
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+marketingDb());var s=c.createStatement()) {
            s.executeUpdate("CREATE TRIGGER fail_revocation BEFORE INSERT ON marketing_reward_revocation BEGIN SELECT RAISE(ABORT,'injected'); END");
        }
        assertEquals("EVENT_STORAGE_FAILURE",assertThrows(EventException.class,()->correctionAt(T.plusSeconds(4))
                .revokeFull(fact("f"),"a")).code());
        var committed=core(T.plusSeconds(4)).findRevocation(request.caller(),request.requestId()).orElseThrow();
        assertNull(repo().readFullRevocation(fact("f"),"a"));
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+marketingDb());var s=c.createStatement()) {
            s.executeUpdate("DROP TRIGGER fail_revocation");
        }
        var result=correctionAt(T.plusSeconds(5)).revokeFull(fact("f"),"a");
        assertEquals(committed.id(),result.receiptId());
        assertEquals(committed,core(T.plusSeconds(5)).findRevocation(request.caller(),request.requestId()).orElseThrow());
        assertEquals(2,ledger(T.plusSeconds(5)).page(new Ledger.Filter("account")).transactions().size());
        assertEquals(new Quantity(0,2),core(T.plusSeconds(5)).balance("account"));
    }

    @Test void fullRetryAfterLegitimateRefundCanClearShortfallButNeverAutoReleases() {
        grantedForCorrection();
        var source=new SourceRef("usage","job","use");
        var consumption=core(T.plusSeconds(3)).consume(new ConsumptionRequest("usage","use","account",new Quantity(40,2),"video",source));
        correct("trusted","c","c","f","b","account");
        assertEquals(RewardRevocationResult.State.WAIT_COORDINATION,correctionAt(T.plusSeconds(4)).revokeFull(fact("f"),"a").state());
        core(T.plusSeconds(5)).refund(new Correction.Refund("usage","refund","account",Correction.OriginalKind.CONSUMPTION,
                consumption.id(),new Quantity(40,2),source));
        assertEquals(new Quantity(100,2),core(T.plusSeconds(5)).balance("account"));
        assertEquals(RewardRevocationResult.State.REVOKED,correctionAt(T.plusSeconds(6)).revokeFull(fact("f"),"a").state());
        assertEquals(new Quantity(0,2),core(T.plusSeconds(6)).balance("account"));
    }

    @Test void successfulFullRevocationDoesNotResetOnceFrequency() {
        open("account","b");
        var c=config("a",100,null);
        admin(T).createDraft("a",new CampaignConfig(c.eventType(),c.fixedRewardUnits(),c.scale(),c.startsAt(),c.endsAt(),
                null,null,List.of(new FrequencyPolicy(FrequencyPolicy.Period.ONCE,1,"UTC")),null,null,c.rewardSettings(),null),"ops","draft");
        admin(T).publish("a",1,"ops","publish");
        receive("m","f","b","account");
        fulfillment(T.plusSeconds(2)).fulfill(fact("f"),"a");
        correct("trusted","c","c","f","b","account");
        assertEquals(RewardRevocationResult.State.REVOKED,correctionAt(T.plusSeconds(3)).revokeFull(fact("f"),"a").state());
        assertTrue(receive("next","next","b","account").selections().isEmpty());
        assertEquals(PENDING,receive("other","other","other","other").selections().getFirst().state());
    }

    private PersistentRewardCorrection partialService(Instant at) {
        return new PersistentRewardCorrection(new BusinessEventValidator((s,e)->s.equals("operator"),clock(at),
                List.of(PersistentRewardCorrection.PARTIAL_SCHEMA)),new SqliteRewardRepository(marketingDb(),clock(at)),core(at));
    }

    private EventReceiptResult authorize(String source,String message,String id,String beneficiary,String account,long units,long scale) {
        var at=T.plusSeconds(5);
        var schema=PersistentRewardCorrection.PARTIAL_SCHEMA;
        return partialService(at).receivePartialAuthorization(source,new EventSubmission(message,schema.factDomain(),id,
                schema.eventType(),1,at,"operator-1",beneficiary,account,Map.of("originalDomain","registration","originalFact","f",
                "campaign","a","units",units,"scale",scale,"reason","approved partial recovery")));
    }

    private BusinessEvent.FactIdentity authorization(String id) {
        return new BusinessEvent.FactIdentity(PersistentRewardCorrection.PARTIAL_SCHEMA.factDomain(),id);
    }

    private ConsumptionReceipt preparePartial() {
        grantedForCorrection();
        var consumption=core(T.plusSeconds(3)).consume(new ConsumptionRequest("usage","use","account",new Quantity(40,2),"video",
                new SourceRef("usage","job","use")));
        correct("trusted","c","c","f","b","account");
        assertEquals(RewardRevocationResult.State.WAIT_COORDINATION,correctionAt(T.plusSeconds(4)).revokeFull(fact("f"),"a").state());
        return consumption;
    }

    @Test void approvedPartialRevocationsAreExactIndependentAndLeaveResponsibility() {
        var consumption=preparePartial();
        assertEquals(EventReceiptResult.Disposition.RECEIVED,authorize("operator","p1","p1","b","account",30,2).disposition());
        var service=partialService(T.plusSeconds(6));
        var first=service.revokePartial(authorization("p1"));
        assertEquals(new Quantity(30,2),first.effects().getFirst().quantity());
        assertEquals(new Quantity(30,2),core(T.plusSeconds(6)).balance("account"));
        var responsibility=service.responsibility(fact("f"),"a");
        assertEquals(new Quantity(100,2),responsibility.original());
        assertEquals(new Quantity(30,2),responsibility.revoked());
        assertEquals(new Quantity(70,2),responsibility.remaining());
        assertEquals(first,partialService(T.plusSeconds(7)).revokePartial(authorization("p1")));
        assertEquals(EventReceiptResult.Disposition.RECEIVED,authorize("operator","p2","p2","b","account",30,2).disposition());
        var second=partialService(T.plusSeconds(8)).revokePartial(authorization("p2"));
        assertNotEquals(first.id(),second.id());
        assertEquals(first.effects().getFirst().batchId(),second.effects().getFirst().batchId());
        assertEquals(new Quantity(40,2),service.responsibility(fact("f"),"a").remaining());
        assertEquals(new Quantity(0,2),core(T.plusSeconds(8)).balance("account"));
        assertEquals("PARTIAL_REVOCATION_RECORDED",assertThrows(EventException.class,()->correctionAt(T.plusSeconds(9))
                .revokeFull(fact("f"),"a")).code());
        core(T.plusSeconds(10)).refund(new Correction.Refund("usage","refund","account",Correction.OriginalKind.CONSUMPTION,
                consumption.id(),new Quantity(40,2),new SourceRef("usage","job","refund")));
        authorize("operator","p3","p3","b","account",40,2);
        partialService(T.plusSeconds(11)).revokePartial(authorization("p3"));
        assertEquals(new Quantity(0,2),service.responsibility(fact("f"),"a").remaining());
        assertEquals(BUDGET_INSUFFICIENT,receive("next","next","other","other").selections().getFirst().state());
    }

    @Test void partialAuthorizationRequiresTrustedSourceExactTargetAndPositiveMatchingUnits() {
        preparePartial();
        assertEquals("UNTRUSTED_EVENT",assertThrows(EventException.class,()->authorize("untrusted","p","p","b","account",20,2)).code());
        assertEquals("CORRECTION_ORIGINAL_MISMATCH",assertThrows(EventException.class,()->authorize("operator","p","p","other","account",20,2)).code());
        assertEquals("INVALID_PARTIAL_QUANTITY",assertThrows(EventException.class,()->authorize("operator","p","p","b","account",0,2)).code());
        assertEquals("INVALID_PARTIAL_QUANTITY",assertThrows(EventException.class,()->authorize("operator","p","p","b","account",20,1)).code());
        assertEquals("INVALID_PARTIAL_QUANTITY",assertThrows(EventException.class,()->authorize("operator","p","p","b","account",100,2)).code());
        assertEquals("PARTIAL_AUTHORIZATION_NOT_FOUND",assertThrows(EventException.class,()->partialService(T.plusSeconds(6))
                .revokePartial(authorization("p"))).code());
        assertEquals(new Quantity(60,2),core(T.plusSeconds(6)).balance("account"));
    }

    @Test void partialApprovalDoesNotReserveOrSilentlyReduceInsufficientAmount() {
        preparePartial();
        authorize("operator","p","p","b","account",70,2);
        var shortage=assertThrows(Correction.RevocationRejected.class,()->partialService(T.plusSeconds(6)).revokePartial(authorization("p")));
        assertEquals(new Quantity(70,2),shortage.shortfalls().getFirst().requested());
        assertEquals(new Quantity(60,2),shortage.shortfalls().getFirst().current().remaining());
        assertNull(repo().partialAuthorization(authorization("p")).receiptId());
        assertEquals(new Quantity(100,2),partialService(T.plusSeconds(6)).responsibility(fact("f"),"a").remaining());
        assertEquals(new Quantity(60,2),core(T.plusSeconds(6)).balance("account"));
    }

    @Test void partialAuthorizationRequiresRecordedFullShortfallAndDeduplicatesFacts() {
        grantedForCorrection();
        correct("trusted","c","c","f","b","account");
        assertEquals("REWARD_NOT_WAITING_COORDINATION",assertThrows(EventException.class,()->authorize("operator","p","p","b","account",20,2)).code());
        core(T.plusSeconds(3)).consume(new ConsumptionRequest("usage","use","account",new Quantity(40,2),"video",
                new SourceRef("usage","job","use")));
        correctionAt(T.plusSeconds(4)).revokeFull(fact("f"),"a");
        assertEquals(EventReceiptResult.Disposition.RECEIVED,authorize("operator","p","p","b","account",20,2).disposition());
        assertEquals(EventReceiptResult.Disposition.MESSAGE_REPLAY,authorize("operator","p","p","b","account",20,2).disposition());
        assertEquals(EventReceiptResult.Disposition.FACT_REPLAY,authorize("operator","alias","p","b","account",20,2).disposition());
        assertEquals("FACT_CONFLICT",assertThrows(EventException.class,()->authorize("operator","conflict","p","b","account",21,2)).code());
        var result=partialService(T.plusSeconds(6)).revokePartial(authorization("p"));
        assertEquals(result.id(),repo().partialAuthorization(authorization("p")).receiptId());
    }

    @Test void partialCoreCommitRecoversOriginalReceiptAfterMarketingWriteFailure() throws Exception {
        preparePartial();
        authorize("operator","p","p","b","account",20,2);
        var approved=repo().partialAuthorization(authorization("p"));
        var original=repo().fenceCorrection(fact("f"),"a").termination();
        var request=PersistentRewardCorrection.partialRequestFor(approved,original.plan(),original.completion());
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+marketingDb());var s=c.createStatement()) {
            s.executeUpdate("CREATE TRIGGER fail_partial BEFORE UPDATE OF receipt_id ON marketing_reward_partial_authorization BEGIN SELECT RAISE(ABORT,'injected'); END");
        }
        assertEquals("EVENT_STORAGE_FAILURE",assertThrows(EventException.class,()->partialService(T.plusSeconds(6))
                .revokePartial(authorization("p"))).code());
        var committed=core(T.plusSeconds(6)).findRevocation(request.caller(),request.requestId()).orElseThrow();
        assertNull(repo().partialAuthorization(authorization("p")).receiptId());
        assertEquals(new Quantity(100,2),partialService(T.plusSeconds(6)).responsibility(fact("f"),"a").remaining());
        assertEquals(new Quantity(40,2),core(T.plusSeconds(6)).balance("account"));
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+marketingDb());var s=c.createStatement()) {
            s.executeUpdate("DROP TRIGGER fail_partial");
        }
        assertEquals(committed,partialService(T.plusSeconds(7)).revokePartial(authorization("p")));
        assertEquals(committed.id(),repo().partialAuthorization(authorization("p")).receiptId());
        assertEquals(new Quantity(80,2),partialService(T.plusSeconds(7)).responsibility(fact("f"),"a").remaining());
        assertEquals(3,ledger(T.plusSeconds(7)).page(new Ledger.Filter("account")).transactions().size());
    }

    @Test void concurrentAuthorizedAmountsDoNotOverRevokeAndPreserveExactResponsibility() throws Exception {
        preparePartial();
        authorize("operator","p1","p1","b","account",40,2);
        authorize("operator","p2","p2","b","account",40,2);
        var gate=new java.util.concurrent.CountDownLatch(1);
        try (var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Boolean> first=()->{
                gate.await();
                try {
                    partialService(T.plusSeconds(6)).revokePartial(authorization("p1"));
                    return true;
                } catch (Correction.RevocationRejected e) {
                    return false;
                }
            };
            java.util.concurrent.Callable<Boolean> second=()->{
                gate.await();
                try {
                    partialService(T.plusSeconds(6)).revokePartial(authorization("p2"));
                    return true;
                } catch (Correction.RevocationRejected e) {
                    return false;
                }
            };
            var a=pool.submit(first);
            var b=pool.submit(second);
            gate.countDown();
            assertNotEquals(a.get(20,java.util.concurrent.TimeUnit.SECONDS),b.get(20,java.util.concurrent.TimeUnit.SECONDS));
        }
        assertEquals(new Quantity(60,2),partialService(T.plusSeconds(7)).responsibility(fact("f"),"a").remaining());
        assertEquals(new Quantity(20,2),core(T.plusSeconds(7)).balance("account"));
    }

    @Test void partialAuthorizationReceiptAndLinkAreAtomicAndNeverOrdinaryRewardEvents() throws Exception {
        preparePartial();
        var schema=PersistentRewardCorrection.PARTIAL_SCHEMA;
        var at=T.plusSeconds(5);
        var submission=new EventSubmission("p",schema.factDomain(),"p",schema.eventType(),1,at,"operator-1","b","account",
                Map.of("originalDomain","registration","originalFact","f","campaign","a","units",20L,"scale",2L,"reason","approved"));
        var validator=new BusinessEventValidator((s,e)->true,clock(at),List.of(schema));
        assertEquals("INVALID_REWARD_EVENT",assertThrows(EventException.class,()->new PersistentRewardIntake(validator,
                new SqliteRewardRepository(marketingDb(),clock(at))).receive("operator",submission,2)).code());
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+marketingDb());var s=c.createStatement()) {
            s.executeUpdate("CREATE TRIGGER fail_partial_authorization BEFORE INSERT ON marketing_reward_partial_authorization BEGIN SELECT RAISE(ABORT,'injected'); END");
        }
        assertEquals("EVENT_STORAGE_FAILURE",assertThrows(EventException.class,()->partialService(at).receivePartialAuthorization("operator",submission)).code());
        assertEquals("PARTIAL_AUTHORIZATION_NOT_FOUND",assertThrows(EventException.class,()->repo().partialAuthorization(authorization("p"))).code());
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+marketingDb());var s=c.createStatement()) {
            s.executeUpdate("DROP TRIGGER fail_partial_authorization");
        }
        assertEquals(EventReceiptResult.Disposition.RECEIVED,partialService(at).receivePartialAuthorization("operator",submission).disposition());
        assertEquals(new Quantity(20,2),repo().partialAuthorization(authorization("p")).quantity());
    }

    private PersistentRewardAudit auditAt(Instant at) {
        return new PersistentRewardAudit(repo(),core(at));
    }

    @Test void auditEarlyCorrectionAndConfirmedCancellationWithoutMutatingPlan() {
        publish("a",100,100L);
        correct("trusted","c","c","f","b","account");
        var waiting=auditAt(T.plusSeconds(2)).audit(fact("f"),"a");
        assertEquals(PersistentRewardAudit.Status.WAITING,waiting.status());
        assertNull(waiting.snapshot().selection());
        assertEquals(1,waiting.snapshot().corrections().size());
        assertEquals(FAILED_FINAL,receive("m","f","b","account").selections().getFirst().state());
        var cancelled=auditAt(T.plusSeconds(3)).audit(fact("f"),"a");
        assertEquals(PersistentRewardAudit.Status.MATCHED,cancelled.status());
        assertFalse(cancelled.grantVerified());
        assertEquals(FAILED_FINAL,cancelled.snapshot().selection().state());
    }

    @Test void auditPartialAndFullReceiptHistoryAndExactOriginalBatchTotals() {
        preparePartial();
        authorize("operator","p","p","b","account",20,2);
        partialService(T.plusSeconds(6)).revokePartial(authorization("p"));
        var report=auditAt(T.plusSeconds(7)).audit(fact("f"),"a");
        assertEquals(PersistentRewardAudit.Status.MATCHED,report.status());
        assertTrue(report.grantVerified());
        assertEquals(new Quantity(20,2),report.marketingRevoked());
        assertEquals(report.marketingRevoked(),report.coreRevoked());
        assertEquals(1,report.snapshot().partials().size());
        assertEquals(report,auditAt(T.plusSeconds(7)).audit(fact("f"),"a"));
    }

    @Test void auditMissingGrantAndWrongGrantLinkNeverClaimsVerifiedDelivery() throws Exception {
        grantedForCorrection();
        correct("trusted","c","c","f","b","account");
        var emptyCore=new GrantService(new SqliteGrantStore(temp.resolve("empty-core.db")),clock(T.plusSeconds(4)));
        var missing=new PersistentRewardAudit(repo(),emptyCore).audit(fact("f"),"a");
        assertEquals(PersistentRewardAudit.Status.ANOMALY,missing.status());
        assertFalse(missing.grantVerified());
        assertTrue(missing.findings().stream().anyMatch(f->f.code().equals("GRANT_RECEIPT_MISSING")));
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+marketingDb());var s=c.createStatement()) {
            s.executeUpdate("UPDATE marketing_reward_completion SET grant_id='wrong-grant'");
        }
        var wrong=auditAt(T.plusSeconds(4)).audit(fact("f"),"a");
        assertEquals(PersistentRewardAudit.Status.ANOMALY,wrong.status());
        assertFalse(wrong.grantVerified());
        assertTrue(wrong.findings().stream().anyMatch(f->f.code().equals("GRANT_RECEIPT_MISMATCH")));
        assertEquals(new Quantity(100,2),core(T.plusSeconds(4)).balance("account"));
    }

    @Test void auditUnrecordedPartialCommitAndTamperedLinkWithoutRepair() throws Exception {
        preparePartial();
        authorize("operator","p","p","b","account",20,2);
        var approved=repo().partialAuthorization(authorization("p"));
        var original=repo().fenceCorrection(fact("f"),"a").termination();
        var request=PersistentRewardCorrection.partialRequestFor(approved,original.plan(),original.completion());
        core(T.plusSeconds(6)).revoke(request);
        var missing=auditAt(T.plusSeconds(7)).audit(fact("f"),"a");
        assertEquals(PersistentRewardAudit.Status.ANOMALY,missing.status());
        assertEquals(new Quantity(0,2),missing.marketingRevoked());
        assertEquals(new Quantity(20,2),missing.coreRevoked());
        assertTrue(missing.findings().stream().anyMatch(f->f.code().equals("REVOCATION_UNRECORDED")));
        assertNull(repo().partialAuthorization(authorization("p")).receiptId());
        partialService(T.plusSeconds(8)).revokePartial(authorization("p"));
        assertEquals(PersistentRewardAudit.Status.MATCHED,auditAt(T.plusSeconds(9)).audit(fact("f"),"a").status());
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+marketingDb());var s=c.createStatement()) {
            s.executeUpdate("UPDATE marketing_reward_partial_authorization SET receipt_id='wrong-revocation'");
        }
        var wrong=auditAt(T.plusSeconds(10)).audit(fact("f"),"a");
        assertTrue(wrong.findings().stream().anyMatch(f->f.code().equals("REVOCATION_RECEIPT_MISMATCH")));
        assertEquals(PersistentRewardAudit.Status.ANOMALY,wrong.status());
        assertEquals("wrong-revocation",repo().partialAuthorization(authorization("p")).receiptId());
    }

    @Test void auditDetectsUntrackedCoreRevocationEvenIfGrantReceiptMatches() {
        var grant=grantedForCorrection();
        correct("trusted","c","c","f","b","account");
        var request=new Correction.Revoke(grant.caller(),"outside-protocol","account",grant.id(),
                List.of(new ConsumptionAllocation(grant.batches().getFirst().id(),new Quantity(20,2))),
                new SourceRef("marketing","test","outside"));
        core(T.plusSeconds(4)).revoke(request);
        var report=auditAt(T.plusSeconds(5)).audit(fact("f"),"a");
        assertEquals(PersistentRewardAudit.Status.ANOMALY,report.status());
        assertEquals(new Quantity(0,2),report.marketingRevoked());
        assertEquals(new Quantity(20,2),report.coreRevoked());
        assertTrue(report.findings().stream().anyMatch(f->f.code().equals("CORE_REVOCATION_TOTAL_MISMATCH")));
    }

    @Test void auditDetectsMissingRevocationReceiptAndDoesNotIssueIt() throws Exception {
        preparePartial();
        authorize("operator","p","p","b","account",20,2);
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+marketingDb());var s=c.createStatement()) {
            s.executeUpdate("UPDATE marketing_reward_partial_authorization SET receipt_id='missing-receipt'");
        }
        var report=auditAt(T.plusSeconds(7)).audit(fact("f"),"a");
        assertEquals(PersistentRewardAudit.Status.ANOMALY,report.status());
        assertTrue(report.findings().stream().anyMatch(f->f.code().equals("REVOCATION_RECEIPT_MISSING")));
        assertEquals(new Quantity(20,2),report.marketingRevoked());
        assertEquals(new Quantity(0,2),report.coreRevoked());
        assertEquals(new Quantity(60,2),core(T.plusSeconds(7)).balance("account"));
        assertEquals("missing-receipt",repo().partialAuthorization(authorization("p")).receiptId());
    }

    @Test void auditUnknownCommittedGrantIsNotARepairOperation() throws Exception {
        open("account","b");
        publish("a",100,100L);
        var chosen=receive("m","f","b","account").selections().getFirst();
        var work=repo().begin(fact("f"),"a");
        var actual=core(T.plusSeconds(2)).grant(PersistentRewardFulfillment.requestFor(chosen.plan()));
        repo().endAttempt(fact("f"),"a",work.attemptId());
        var report=auditAt(T.plusSeconds(3)).audit(fact("f"),"a");
        assertEquals(PersistentRewardAudit.Status.ANOMALY,report.status());
        assertFalse(report.grantVerified());
        assertTrue(report.findings().stream().anyMatch(f->f.code().equals("GRANT_UNRECORDED")));
        assertEquals(UNKNOWN,receive("m","f","b","account").selections().getFirst().state());
        assertEquals(0,rows("marketing_reward_completion"));
        assertEquals(actual,fulfillment(T.plusSeconds(4)).recover(fact("f"),"a"));
        assertEquals(PersistentRewardAudit.Status.MATCHED,auditAt(T.plusSeconds(5)).audit(fact("f"),"a").status());
    }

    @Test void auditEarlyCorrectionWrongAccountReportsAnomalyButDoesNotBlockLegitimateReward() {
        open("account","b");
        publish("a",100,100L);
        correct("trusted","c","c","f","b","other");
        assertEquals(PENDING,receive("m","f","b","account").selections().getFirst().state());
        var report=auditAt(T.plusSeconds(2)).audit(fact("f"),"a");
        assertEquals(PersistentRewardAudit.Status.ANOMALY,report.status());
        assertTrue(report.findings().stream().anyMatch(f->f.code().equals("CORRECTION_ORIGINAL_MISMATCH")));
        assertEquals(PENDING,report.snapshot().selection().state());
        assertEquals(new Quantity(100,2),fulfillment(T.plusSeconds(3)).fulfill(fact("f"),"a").batches().getFirst().originalQuantity());
    }

    @Test void auditReopenRetainsFrozenVersionAndOccupationAfterSuccessfulCorrection() {
        open("account","b");
        publish("a",100,1000L);
        var chosen=receive("m","f","b","account").selections().getFirst();
        var edit=admin(T.plusSeconds(2));
        edit.saveDraft("a",config("a",250,1000L),2,"ops","change");
        edit.publish("a",3,"ops","publish");
        fulfillment(T.plusSeconds(3)).fulfill(fact("f"),"a");
        correct("trusted","c","c","f","b","account");
        correctionAt(T.plusSeconds(4)).revokeFull(fact("f"),"a");
        var report=auditAt(T.plusSeconds(5)).audit(fact("f"),"a");
        assertEquals(PersistentRewardAudit.Status.MATCHED,report.status());
        assertEquals(chosen.plan(),report.snapshot().selection().plan());
        assertEquals(SUCCEEDED,report.snapshot().selection().state());
        assertEquals(new Quantity(100,2),report.marketingRevoked());
        assertEquals(report.marketingRevoked(),report.coreRevoked());
        assertEquals(1,report.snapshot().corrections().size());
    }

    @Test void campaignSummarySeparatesOccupationFromSuccessAcrossVersionsAndReopen() {
        open("account","b");
        publish("a",100,300L);
        publish("other",25,null);
        receive("m1","f1","b","account");
        fulfillment(T.plusSeconds(2)).fulfill(fact("f1"),"a");
        receive("m2","f2","b2","missing");
        assertThrows(DomainException.class,()->fulfillment(T.plusSeconds(2)).fulfill(fact("f2"),"a"));
        receive("m3","f3","b3","other");
        receive("m4","f4","b4","other");
        var query=new PersistentCampaignRewardQuery(repo(),(actor,id,action)->actor.equals("ops"));
        var before=query.read("a","ops");
        assertEquals(300L,before.maximumUnits());
        assertEquals(300,before.occupiedUnits());
        assertEquals(100,before.succeededUnits());
        assertEquals(0L,before.remainingUnits());
        assertEquals(Map.of(PENDING,1L,UNKNOWN,1L,SUCCEEDED,1L,BUDGET_INSUFFICIENT,1L,FAILED_FINAL,0L),
                before.counts());
        repo().recordTrustedOutcome(fact("f3"),"a",SqliteRewardRepository.TrustedOutcome.CONFIRMED_TERMINATED_UNGRANTED);
        var edit=admin(T.plusSeconds(2));
        edit.saveDraft("a",config("a",250,500L),2,"ops","change");
        edit.publish("a",3,"ops","publish");
        correct("trusted","c","c","f1","b","account");
        correctionAt(T.plusSeconds(4)).revokeFull(fact("f1"),"a");
        var after=new PersistentCampaignRewardQuery(repo(),(actor,id,action)->true).read("a","ops");
        assertEquals(2,after.publishedRevision());
        assertEquals(2,after.scale());
        assertEquals(500L,after.maximumUnits());
        assertEquals(200,after.occupiedUnits());
        assertEquals(100,after.succeededUnits());
        assertEquals(300L,after.remainingUnits());
        assertEquals(Map.of(PENDING,0L,UNKNOWN,1L,SUCCEEDED,1L,BUDGET_INSUFFICIENT,1L,FAILED_FINAL,1L),
                after.counts());
        assertEquals(new Quantity(0,2),core(T.plusSeconds(5)).balance("account"));
        assertEquals(100,query.read("other","ops").occupiedUnits());
        assertNull(query.read("other","ops").remainingUnits());
    }

    @Test void campaignSummaryIsAuthorizedAndHandlesEmptyPublishedCampaign() {
        publish("empty",100,0L);
        admin(T).createDraft("draft",config("draft",100,100L),"ops","draft");
        var query=new PersistentCampaignRewardQuery(repo(),(actor,id,action)->actor.equals("ops")
                && action==CampaignAuthorization.Action.READ);
        var empty=query.read("empty","ops");
        assertEquals(0,empty.occupiedUnits());
        assertEquals(0L,empty.remainingUnits());
        assertEquals(0,empty.counts().values().stream().mapToLong(Long::longValue).sum());
        assertEquals("FORBIDDEN",assertThrows(CampaignException.class,()->query.read("missing","outsider")).code());
        assertEquals("CAMPAIGN_NOT_FOUND",assertThrows(CampaignException.class,()->query.read("missing","ops")).code());
        assertEquals("CAMPAIGN_NOT_PUBLISHED",assertThrows(CampaignException.class,()->query.read("draft","ops")).code());
    }
}
