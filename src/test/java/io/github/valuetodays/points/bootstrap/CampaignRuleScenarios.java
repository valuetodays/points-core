package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.valuetodays.points.marketing.application.PersistentCampaignAdministration;
import io.github.valuetodays.points.marketing.domain.*;
import io.github.valuetodays.points.marketing.infrastructure.SqliteCampaignRepository;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class CampaignRuleScenarios {
    private CampaignRuleScenarios() {}

    static void execute(ScenarioRunner.Scenario scenario, Path db) {
        var given=scenario.given();
        fields(given,Set.of("schemaVersion","registeredVersion","condition"));
        fields(scenario.then(),Set.of("result"));
        var config=new CampaignConfig("payment.confirmed",100L,0,Instant.EPOCH,Instant.EPOCH.plusSeconds(60),
                schema(version(given.required("schemaVersion"))),ConditionScenarios.condition(given.required("condition")));
        var repository=new SqliteCampaignRepository(db);
        var app=new PersistentCampaignAdministration(repository,(actor,id,action)->true,
                Clock.fixed(Instant.EPOCH,ZoneOffset.UTC),Set.of("payment.confirmed"),
                List.of(schema(version(given.required("registeredVersion")))));
        app.createDraft(scenario.id(),config,"ops","draft");
        String result;
        var preview=app.preview(scenario.id(),1,"ops");
        try {
            app.publish(scenario.id(),1,"ops","publish");
            var historical=new SqliteCampaignRepository(db).find(scenario.id()).orElseThrow().revisions().getFirst();
            assertEquals(config,historical.config());
            result="PUBLISHED:"+historical.config().ruleSchema().version();
        } catch (CampaignException ex) {
            var view=app.read(scenario.id(),"ops");
            assertEquals(1,view.version());
            assertEquals(List.of(),view.revisions());
            result=String.join(",",preview.problems())+":"+ex.code();
        }
        assertEquals(scenario.then().required("result").textValue(),result);
    }
    private static EventSchema schema(int v) {
        return new EventSchema("payment.confirmed",v,"payments",Map.of("units",new EventSchema.Field(EventSchema.Kind.INTEGER,true),
                "first",new EventSchema.Field(EventSchema.Kind.BOOLEAN,false)));
    }
    private static int version(JsonNode node) {
        if (!node.isIntegralNumber() || !node.canConvertToInt() || node.intValue() <= 0) {
            throw new IllegalArgumentException("Invalid schema version");
        }
        return node.intValue();
    }
    private static void fields(JsonNode node,Set<String> expected) {
        var keys=new HashSet<String>();
        node.fieldNames().forEachRemaining(keys::add);
        if (!node.isObject() || !keys.equals(expected)) {
            throw new IllegalArgumentException("Unexpected fields "+keys);
        }
    }
}
