package io.github.valuetodays.points.bootstrap;

import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.marketing.application.*;
import io.github.valuetodays.points.marketing.domain.*;
import io.github.valuetodays.points.marketing.infrastructure.*;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.sql.DriverManager;
import static org.junit.jupiter.api.Assertions.*;

final class RewardConcurrencyScenarios {
    static void execute(ScenarioRunner.Scenario scenario,Path db) throws Exception {
        var given=scenario.given();
        var at=Instant.EPOCH;
        var clock=Clock.fixed(at,ZoneOffset.UTC);
        var schema=new EventSchema("registration.completed",1,"registration",Map.of());
        var admin=new PersistentCampaignAdministration(new SqliteCampaignRepository(db),(s,i,a)->true,clock,
                Set.of(schema.eventType()),List.of(schema));
        var maximum=given.required("budget");
        if (!maximum.isNull() && (!maximum.isIntegralNumber() || !maximum.canConvertToLong())) {
            throw new IllegalArgumentException("Invalid scenario budget");
        }
        var terms=new RewardSettings("gift",new SourceRef("marketing","campaign","a"),UsageScope.ANY,null,null,null,0);
        var once=given.required("once");
        if (!once.isBoolean()) {
            throw new IllegalArgumentException("Expected boolean");
        }
        admin.createDraft("a",new CampaignConfig(schema.eventType(),100L,0,at,at.plusSeconds(60),null,null,
                once.booleanValue()?List.of(new FrequencyPolicy(FrequencyPolicy.Period.ONCE,1,"UTC")):List.of(),
                null,null,terms,maximum.isNull()?null:maximum.longValue()),"ops","draft");
        admin.publish("a",1,"ops","publish");
        var jobs=new ArrayList<Callable<RewardIntakeResult>>();
        var events=given.required("events");
        if (!events.isArray() || events.size()<2 || events.size()>16) {
            throw new IllegalArgumentException("Expected 2..16 concurrent events");
        }
        for (var row:events) {
            var app=new PersistentRewardIntake(new BusinessEventValidator((s,e)->true,clock,List.of(schema)),
                    new SqliteRewardRepository(db,clock));
            var submission=new EventSubmission(row.required("message").textValue(),"registration",row.required("fact").textValue(),
                    schema.eventType(),1,at,"subject",row.required("beneficiary").textValue(),row.required("account").textValue(),Map.of());
            jobs.add(()->app.receive("trusted",submission,0));
        }
        var ready=new CountDownLatch(jobs.size());
        var start=new CountDownLatch(1);
        var actual=new ArrayList<String>();
        try (var pool=Executors.newFixedThreadPool(jobs.size())) {
            var futures=new ArrayList<Future<RewardIntakeResult>>();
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
                assertTrue(ready.await(10,TimeUnit.SECONDS));
            } finally {
                start.countDown();
            }
            for (var future:futures) {
                var result=future.get(20,TimeUnit.SECONDS);
                actual.add(result.qualification().disposition()+":"+
                        String.join(",",result.selections().stream().map(s->s.plan().campaignId()+":"+s.state()).toList()));
            }
        }
        var expected=new ArrayList<String>();
        for (var row:scenario.then().required("results")) {
            expected.add(row.textValue());
        }
        Collections.sort(actual);
        Collections.sort(expected);
        assertEquals(expected,actual);
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db);var s=c.createStatement();
             var r=s.executeQuery("SELECT COALESCE(SUM(units),0),COUNT(*) FROM marketing_reward_selection WHERE state='PENDING'")) {
            assertTrue(r.next());
            assertEquals(scenario.then().required("occupiedUnits").longValue(),r.getLong(1));
            assertEquals(scenario.then().required("pendingCount").longValue(),r.getLong(2));
        }
    }
}
