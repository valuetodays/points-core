package io.github.valuetodays.points.marketing.infrastructure;

import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.marketing.application.*;
import io.github.valuetodays.points.marketing.domain.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.valuetodays.points.marketing.application.RewardIntakeResult.State.*;

class SqliteRewardRepositoryTest {
    @TempDir Path temp;
    private static final Instant T=Instant.EPOCH;
    private static final String TYPE="registration.completed";
    private static final EventSchema SCHEMA=new EventSchema(TYPE,1,"registration",Map.of());
    private Path db() { return temp.resolve("marketing.db"); }
    private Clock clock(Instant at) { return Clock.fixed(at,ZoneOffset.UTC); }
    private PersistentCampaignAdministration admin(Instant at) {
        return new PersistentCampaignAdministration(new SqliteCampaignRepository(db()),(s,id,a)->true,
                clock(at),Set.of(TYPE),List.of(SCHEMA));
    }
    private PersistentRewardIntake intake(Instant at) {
        return new PersistentRewardIntake(new BusinessEventValidator((s,e)->s.equals("trusted"),clock(at),List.of(SCHEMA)),
                new SqliteRewardRepository(db(),clock(at)));
    }
    private CampaignConfig config(String id,long units,Long cap,boolean once,String group,int priority) {
        var settings=new RewardSettings("gift",new SourceRef("marketing","campaign",id),UsageScope.only(List.of("video","image")),
                null,Duration.ofDays(30),group,priority);
        return new CampaignConfig(TYPE,units,2,T,T.plusSeconds(3600),null,null,
                once?List.of(new FrequencyPolicy(FrequencyPolicy.Period.ONCE,1,"UTC")):List.of(),null,null,settings,cap);
    }
    private void publish(String id,CampaignConfig config) {
        admin(T).createDraft(id,config,"ops","draft");
        admin(T).publish(id,1,"ops","publish");
    }
    private EventSubmission event(String message,String fact,String beneficiary,String account) {
        return new EventSubmission(message,"registration",fact,TYPE,1,T,"subject",beneficiary,account,Map.of());
    }
    private RewardIntakeResult receive(String message,String fact,String beneficiary,String account) {
        return intake(T.plusSeconds(1)).receive("trusted",event(message,fact,beneficiary,account),2);
    }
    private long count(String table) throws Exception {
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db());var s=c.createStatement();
             var r=s.executeQuery("SELECT COUNT(*) FROM "+table)) {
            assertTrue(r.next());
            return r.getLong(1);
        }
    }

    @Test void storesOriginalAttributesAndBothReplayLayersAfterReopen() throws Exception {
        publish("a",config("a",100,100L,false,null,0));
        var first=receive("m","f","b","account");
        var selection=first.selections().getFirst();
        assertEquals(PENDING,selection.state());
        assertEquals(new Quantity(100,2),selection.plan().item().quantity());
        assertEquals(UsageScope.only(List.of("image","video")),selection.plan().item().scope());
        assertEquals(new SourceRef("marketing","campaign","a"),selection.plan().item().source());
        assertEquals("gift",selection.plan().item().nature());
        assertNull(selection.plan().item().validity().requestedStart());
        assertEquals(T.plus(Duration.ofDays(30)),selection.plan().item().validity().expiresAt());
        assertEquals("account",selection.plan().accountId());
        assertEquals("b",selection.plan().beneficiaryId());
        assertEquals(1L,selection.plan().revision());
        var messageReplay=receive("m","f","b","account");
        var factReplay=receive("alias","f","b","account");
        assertEquals(EventReceiptResult.Disposition.MESSAGE_REPLAY,messageReplay.qualification().disposition());
        assertEquals(EventReceiptResult.Disposition.FACT_REPLAY,factReplay.qualification().disposition());
        assertEquals(first.selections(),messageReplay.selections());
        assertEquals(first.selections(),factReplay.selections());
        assertEquals(1,count("marketing_reward_selection"));
    }

    @Test void budgetIsCampaignWideAndRejectionIsFrozen() throws Exception {
        publish("a",config("a",100,150L,false,null,0));
        assertEquals(PENDING,receive("m1","f1","b1","a1").selections().getFirst().state());
        var denied=receive("m2","f2","b2","a2");
        assertEquals(BUDGET_INSUFFICIENT,denied.selections().getFirst().state());
        assertEquals(100,denied.selections().getFirst().plan().item().quantity().units());
        assertEquals(denied.selections(),receive("alias","f2","b2","a2").selections());
        assertEquals(2,count("marketing_reward_selection"));
    }

    @Test void frequencyCountsOnlyAcceptedRewardsAndUsesBeneficiaryNotAccount() {
        publish("a",config("a",100,200L,true,null,0));
        assertEquals(PENDING,receive("m1","f1","b1","a1").selections().getFirst().state());
        assertTrue(receive("m2","f2","b1","otherAccount").selections().isEmpty());
        assertEquals(PENDING,receive("m3","f3","b2","a2").selections().getFirst().state());
        assertEquals(BUDGET_INSUFFICIENT,receive("m4","f4","b3","a3").selections().getFirst().state());
        assertEquals(BUDGET_INSUFFICIENT,receive("m5","f5","b3","a3").selections().getFirst().state());
    }

    @Test void budgetFailureDoesNotSelectExclusiveLoserButIndependentRewardCanProceed() {
        publish("a",config("a",100,0L,false,"g",10));
        publish("b",config("b",100,100L,false,"g",1));
        publish("c",config("c",100,100L,false,null,0));
        var result=receive("m","f","b","account");
        assertEquals(List.of("a","c"),result.selections().stream().map(s->s.plan().campaignId()).toList());
        assertEquals(List.of(BUDGET_INSUFFICIENT,PENDING),result.selections().stream().map(RewardIntakeResult.Selection::state).toList());
    }

    @Test void writeFailureRollsBackReceiptQualificationAndEverySelection() throws Exception {
        publish("a",config("a",100,100L,false,null,0));
        publish("b",config("b",100,100L,false,null,0));
        intake(T.plusSeconds(1));
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db());var s=c.createStatement()) {
            s.executeUpdate("CREATE TRIGGER fail_plan BEFORE INSERT ON marketing_reward_selection WHEN NEW.campaign_id='b' BEGIN SELECT RAISE(ABORT,'injected'); END");
        }
        assertEquals("EVENT_STORAGE_FAILURE",assertThrows(EventException.class,()->receive("m","f","b","account")).code());
        for (String table:List.of("marketing_event_fact","marketing_event_message","marketing_qualification",
                "marketing_qualification_decision","marketing_reward_plan","marketing_reward_selection")) {
            assertEquals(0,count(table),table);
        }
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db());var s=c.createStatement()) {
            s.executeUpdate("DROP TRIGGER fail_plan");
        }
        var retry=receive("m","f","b","account");
        assertEquals(EventReceiptResult.Disposition.RECEIVED,retry.qualification().disposition());
        assertEquals(List.of(PENDING,PENDING),retry.selections().stream().map(RewardIntakeResult.Selection::state).toList());
    }

    @Test void legacyQualificationCannotBeBackfilledAndEmptyPlanIsFrozen() {
        var clock=clock(T);
        var legacy=new PersistentQualificationIntake(new BusinessEventValidator((s,e)->true,clock,List.of(SCHEMA)),
                new SqliteQualificationRepository(db(),clock));
        legacy.receive("trusted",event("legacy","legacy","b","a"));
        assertEquals("REWARD_PLAN_NOT_FROZEN",assertThrows(EventException.class,
                ()->receive("alias","legacy","b","a")).code());
        var empty=receive("m","f","b","a");
        assertTrue(empty.selections().isEmpty());
        publish("a",config("a",100,100L,false,null,0));
        assertTrue(receive("alias","f","b","a").selections().isEmpty());
    }

    @Test void budgetEditCannotLowerBelowOccupancyAndNewVersionDoesNotResetIt() {
        publish("a",config("a",100,200L,false,null,0));
        assertEquals(PENDING,receive("m1","f1","b1","a1").selections().getFirst().state());
        var edit=admin(T.plusSeconds(1));
        edit.saveDraft("a",config("a",100,99L,false,null,0),2,"ops","lower");
        assertEquals("BUDGET_BELOW_OCCUPIED",assertThrows(CampaignException.class,
                ()->edit.publish("a",3,"ops","reject")).code());
        var unchanged=new SqliteCampaignRepository(db()).find("a").orElseThrow();
        assertEquals(3,unchanged.version());
        assertEquals(200L,unchanged.revisions().getFirst().config().budgetMaximumUnits());
        assertEquals(99L,unchanged.draft().orElseThrow().budgetMaximumUnits());
        edit.saveDraft("a",config("a",120,100L,false,null,0),3,"ops","exact used");
        edit.publish("a",4,"ops","publish");
        var late=receive("m2","f2","b2","a2").selections().getFirst();
        assertEquals(BUDGET_INSUFFICIENT,late.state());
        assertEquals(1L,late.plan().revision());
        assertEquals(100L,late.plan().item().quantity().units());
        assertEquals(PENDING,receive("alias","f1","b1","a1").selections().getFirst().state());
    }

    /** Every job is released together; each intake/repository obtains its own SQLite connection. */
    private static <T> List<T> race(List<Callable<T>> jobs) throws Exception {
        var ready=new CountDownLatch(jobs.size());
        var start=new CountDownLatch(1);
        try (var pool=Executors.newFixedThreadPool(jobs.size())) {
            var futures=new ArrayList<Future<T>>();
            for (var job:jobs) {
                futures.add(pool.submit(()->{
                    ready.countDown();
                    if (!start.await(10,TimeUnit.SECONDS)) {
                        throw new IllegalStateException("race start timeout");
                    }
                    return job.call();
                }));
            }
            try {
                assertTrue(ready.await(10,TimeUnit.SECONDS),"all race workers ready");
            } finally {
                start.countDown();
            }
            var results=new ArrayList<T>();
            for (var future:futures) {
                results.add(future.get(20,TimeUnit.SECONDS));
            }
            return results;
        }
    }

    private long occupiedUnits() throws Exception {
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db());var s=c.createStatement();
             var r=s.executeQuery("SELECT COALESCE(SUM(units),0) FROM marketing_reward_selection WHERE state='PENDING'")) {
            assertTrue(r.next());
            return r.getLong(1);
        }
    }

    @Test void concurrentDistinctBeneficiariesCannotOverspendFinalBudget() throws Exception {
        publish("a",config("a",100,100L,false,null,0));
        var jobs=new ArrayList<Callable<RewardIntakeResult>>();
        for (int i=0;i<8;i++) {
            int n=i;
            var app=intake(T.plusSeconds(1));
            jobs.add(()->app.receive("trusted",event("m"+n,"f"+n,"b"+n,"a"+n),2));
        }
        var results=race(jobs);
        assertTrue(results.stream().allMatch(r->r.qualification().disposition()==EventReceiptResult.Disposition.RECEIVED));
        assertTrue(results.stream().allMatch(r->r.selections().size()==1));
        assertEquals(1,results.stream().filter(r->r.selections().getFirst().state()==PENDING).count());
        assertEquals(7,results.stream().filter(r->r.selections().getFirst().state()==BUDGET_INSUFFICIENT).count());
        assertEquals(100,occupiedUnits());
        assertEquals(8,count("marketing_reward_plan"));
        assertEquals(8,count("marketing_reward_selection"));
        for (int i=0;i<results.size();i++) {
            var replay=receive("alias"+i,"f"+i,"b"+i,"a"+i);
            assertEquals(results.get(i).selections(),replay.selections());
        }
        assertEquals(100,occupiedUnits());
    }

    @Test void concurrentAccountsOfOneBeneficiaryCannotBypassOnceLimit() throws Exception {
        publish("a",config("a",100,null,true,null,0));
        var jobs=new ArrayList<Callable<RewardIntakeResult>>();
        for (int i=0;i<8;i++) {
            int n=i;
            var app=intake(T.plusSeconds(1));
            jobs.add(()->app.receive("trusted",event("m"+n,"f"+n,"same-beneficiary","account"+n),2));
        }
        var results=race(jobs);
        assertTrue(results.stream().allMatch(r->r.qualification().disposition()==EventReceiptResult.Disposition.RECEIVED));
        assertEquals(1,results.stream().filter(r->r.selections().size()==1
                && r.selections().getFirst().state()==PENDING).count());
        assertEquals(7,results.stream().filter(r->r.selections().isEmpty()).count());
        assertEquals(8,count("marketing_reward_plan"));
        assertEquals(1,count("marketing_reward_selection"));
        assertEquals(100,occupiedUnits());
        for (int i=0;i<results.size();i++) {
            assertEquals(results.get(i).selections(),receive("alias"+i,"f"+i,"same-beneficiary","account"+i).selections());
        }
        assertEquals(PENDING,receive("other","other","other-beneficiary","account0").selections().getFirst().state());
        assertEquals(200,occupiedUnits());
    }

    @Test void concurrentMessageAndFactReplaysShareOneOriginalSelection() throws Exception {
        publish("a",config("a",100,100L,false,null,0));
        var jobs=new ArrayList<Callable<RewardIntakeResult>>();
        for (int i=0;i<8;i++) {
            String message=i<4?"same-message":"alias"+i;
            var app=intake(T.plusSeconds(1));
            jobs.add(()->app.receive("trusted",event(message,"fact","b","account"),2));
        }
        var results=race(jobs);
        assertEquals(1,results.stream().filter(r->r.qualification().disposition()==EventReceiptResult.Disposition.RECEIVED).count());
        assertEquals(4,results.stream().filter(r->r.qualification().disposition()==EventReceiptResult.Disposition.FACT_REPLAY).count());
        assertEquals(3,results.stream().filter(r->r.qualification().disposition()==EventReceiptResult.Disposition.MESSAGE_REPLAY).count());
        var first=results.getFirst();
        assertEquals(PENDING,first.selections().getFirst().state());
        assertTrue(results.stream().allMatch(r->r.qualification().receipt().equals(first.qualification().receipt())
                && r.qualification().decisions().equals(first.qualification().decisions())
                && r.selections().equals(first.selections())));
        assertEquals(1,count("marketing_event_fact"));
        assertEquals(5,count("marketing_event_message"));
        assertEquals(1,count("marketing_qualification"));
        assertEquals(1,count("marketing_qualification_decision"));
        assertEquals(1,count("marketing_reward_plan"));
        assertEquals(1,count("marketing_reward_selection"));
        assertEquals(100,occupiedUnits());
    }

    @Test void concurrentBudgetReductionAndOccupationSerialize() throws Exception {
        publish("a",config("a",100,200L,false,null,0));
        var edit=admin(T.plusSeconds(1));
        edit.saveDraft("a",config("a",120,0L,false,null,0),2,"ops","lower");
        var app=intake(T.plusSeconds(1));
        var results=race(List.<Callable<String>>of(
                ()->{
                    try {
                        edit.publish("a",3,"ops","publish");
                        return "PUBLISHED";
                    } catch (CampaignException ex) {
                        return ex.code();
                    }
                },
                ()->app.receive("trusted",event("m","f","b","account"),2).selections().getFirst().state().name()));
        var persisted=new SqliteCampaignRepository(db()).find("a").orElseThrow();
        var replay=receive("alias","f","b","account").selections().getFirst();
        assertEquals(1L,replay.plan().revision());
        assertEquals(100,replay.plan().item().quantity().units());
        if (results.getFirst().equals("PUBLISHED")) {
            assertEquals("BUDGET_INSUFFICIENT",results.getLast());
            assertEquals(BUDGET_INSUFFICIENT,replay.state());
            assertEquals(4,persisted.version());
            assertEquals(0L,persisted.revisions().getLast().config().budgetMaximumUnits());
            assertTrue(persisted.draft().isEmpty());
            assertEquals(0,occupiedUnits());
        } else {
            assertEquals("BUDGET_BELOW_OCCUPIED",results.getFirst());
            assertEquals("PENDING",results.getLast());
            assertEquals(PENDING,replay.state());
            assertEquals(3,persisted.version());
            assertEquals(200L,persisted.revisions().getLast().config().budgetMaximumUnits());
            assertEquals(0L,persisted.draft().orElseThrow().budgetMaximumUnits());
            assertEquals(100,occupiedUnits());
        }
        assertEquals(1,count("marketing_reward_plan"));
        assertEquals(1,count("marketing_reward_selection"));
    }

    @Test void concurrentConflictingFactRejectsLosingMessageAndDoesNotConsumeBudget() throws Exception {
        publish("a",config("a",100,100L,false,null,0));
        var jobs=new ArrayList<Callable<String>>();
        for (int i=0;i<2;i++) {
            int n=i;
            var app=intake(T.plusSeconds(1));
            jobs.add(()->{
                try {
                    return app.receive("trusted",event("m"+n,"same-fact","b","account"+n),2).selections().getFirst().state().name();
                } catch (EventException ex) {
                    return ex.code();
                }
            });
        }
        var results=race(jobs);
        assertEquals(1,results.stream().filter("PENDING"::equals).count());
        assertEquals(1,results.stream().filter("FACT_CONFLICT"::equals).count());
        assertEquals(1,count("marketing_event_fact"));
        assertEquals(1,count("marketing_event_message"));
        assertEquals(1,count("marketing_reward_plan"));
        assertEquals(1,count("marketing_reward_selection"));
        assertEquals(100,occupiedUnits());
    }
}
