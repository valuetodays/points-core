package io.github.valuetodays.points.bootstrap;

import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.marketing.application.*;
import io.github.valuetodays.points.marketing.domain.*;
import io.github.valuetodays.points.marketing.infrastructure.*;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class RewardIntakeScenarios {
    static void execute(ScenarioRunner.Scenario scenario,Path db) {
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
        var cfg=new CampaignConfig(schema.eventType(),100L,0,at,at.plusSeconds(60),null,null,
                once.booleanValue()?List.of(new FrequencyPolicy(FrequencyPolicy.Period.ONCE,1,"UTC")):List.of(),
                null,null,terms,maximum.isNull()?null:maximum.longValue());
        admin.createDraft("a",cfg,"ops","draft");
        admin.publish("a",1,"ops","publish");
        var actual=new ArrayList<String>();
        for (var row:given.required(given.has("steps")?"steps":"events")) {
            if (row.has("outcome")) {
                try {
                    var repo=new SqliteRewardRepository(db,clock);
                    actual.add(repo.recordTrustedOutcome(new BusinessEvent.FactIdentity("registration",row.required("fact").textValue()),"a",
                            SqliteRewardRepository.TrustedOutcome.valueOf(row.required("outcome").textValue())).name());
                } catch (EventException ex) {
                    actual.add(ex.code());
                }
                continue;
            }
            var intake=new PersistentRewardIntake(new BusinessEventValidator((s,e)->true,clock,List.of(schema)),
                    new SqliteRewardRepository(db,clock));
            var submission=new EventSubmission(row.required("message").textValue(),"registration",row.required("fact").textValue(),
                    schema.eventType(),1,at,"subject",row.required("beneficiary").textValue(),row.required("account").textValue(),Map.of());
            var result=intake.receive("trusted",submission,0);
            actual.add(result.qualification().disposition()+":"+
                    String.join(",",result.selections().stream().map(s->s.plan().campaignId()+":"+s.state()).toList()));
        }
        var expected=new ArrayList<String>();
        for (var row:scenario.then().required("results")) {
            expected.add(row.textValue());
        }
        assertEquals(expected,actual);
    }
}
