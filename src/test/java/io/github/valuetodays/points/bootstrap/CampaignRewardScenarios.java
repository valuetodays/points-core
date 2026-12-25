package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.valuetodays.points.marketing.domain.*;
import io.github.valuetodays.points.marketing.application.PersistentCampaignAdministration;
import io.github.valuetodays.points.marketing.infrastructure.SqliteCampaignRepository;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

final class CampaignRewardScenarios {
    private CampaignRewardScenarios() {}
    static void execute(ScenarioRunner.Scenario scenario,Path db) {
        var given=scenario.given();
        fields(given,Set.of("registered","unitsAttribute","paid","currency","scale"));
        fields(scenario.then(),Set.of("result"));
        var schema=new EventSchema("payment.confirmed",1,"payments",Map.of(
                "paid",new EventSchema.Field(EventSchema.Kind.INTEGER,true),
                "base",new EventSchema.Field(EventSchema.Kind.INTEGER,true),
                "currency",new EventSchema.Field(EventSchema.Kind.TEXT,true),
                "scale",new EventSchema.Field(EventSchema.Kind.INTEGER,true)));
        var trusted=new PaymentFactBinding(schema,"paid","currency","scale");
        var binding=new PaymentFactBinding(schema,text(given.required("unitsAttribute")),"currency","scale");
        var t=Instant.EPOCH;
        var config=new CampaignConfig(schema.eventType(),null,2,t,t.plusSeconds(60),null,null,List.of(),
                new RewardPolicy.Proportional("CNY",2,2,5,2,100,null),binding);
        var registered=given.required("registered");
        if (!registered.isBoolean()) {
            throw new IllegalArgumentException("Expected boolean");
        }
        var app=new PersistentCampaignAdministration(new SqliteCampaignRepository(db),(actor,id,action)->true,
                Clock.fixed(t,ZoneOffset.UTC),Set.of(schema.eventType()),List.of(schema),
                registered.booleanValue()?List.of(trusted):List.of());
        app.createDraft(scenario.id(),config,"ops","draft");
        var preview=app.preview(scenario.id(),1,"ops");
        String result;
        try {
            app.publish(scenario.id(),1,"ops","publish");
            var revision=new SqliteCampaignRepository(db).find(scenario.id()).orElseThrow().revisions().getFirst();
            assertEquals(config,revision.config());
            var event=new BusinessEvent(new BusinessEvent.MessageIdentity("pay","m"),new BusinessEvent.FactIdentity("payments","f"),
                    schema.eventType(),schema.version(),t,t,"s","b","a",Map.of("paid",integer(given.required("paid")),
                    "currency",text(given.required("currency")),"scale",integer(given.required("scale")),"base",999999L));
            var outcome=new CampaignRewardEvaluator().evaluate(revision,event,schema,2);
            result=outcome.status()+":"+outcome.units()+":"+outcome.scale();
        } catch (CampaignException ex) {
            var view=app.read(scenario.id(),"ops");
            assertEquals(1,view.version());
            assertTrue(view.revisions().isEmpty());
            result=String.join(",",preview.problems())+":"+ex.code();
        } catch (EventException ex) {
            result=ex.code();
        }
        assertEquals(text(scenario.then().required("result")),result);
    }
    private static long integer(JsonNode node) {
        if (!node.isIntegralNumber() || !node.canConvertToLong()) {
            throw new IllegalArgumentException("Expected integer");
        }
        return node.longValue();
    }
    private static String text(JsonNode node) {
        if (!node.isTextual()) {
            throw new IllegalArgumentException("Expected text");
        }
        return node.textValue();
    }
    private static void fields(JsonNode node,Set<String> expected) {
        var keys=new HashSet<String>();
        node.fieldNames().forEachRemaining(keys::add);
        if (!node.isObject() || !keys.equals(expected)) {
            throw new IllegalArgumentException("Unexpected fields");
        }
    }
}
