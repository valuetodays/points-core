package io.github.valuetodays.points.bootstrap;

import io.github.valuetodays.points.marketing.application.PersistentCampaignAdministration;
import io.github.valuetodays.points.marketing.domain.*;
import io.github.valuetodays.points.marketing.infrastructure.SqliteCampaignRepository;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import com.fasterxml.jackson.databind.JsonNode;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class CampaignBudgetScenarios {
    static void execute(ScenarioRunner.Scenario scenario,Path db) {
        fields(scenario.given(),"budgets");
        fields(scenario.then(),"results","history");
        var rows=array(scenario.given().required("budgets"));
        var result=new ArrayList<String>();
        var start=Instant.parse("2026-12-25T00:00:00Z");
        long version=0;
        int step=0;
        for (var row:rows) {
            Long maximum=row.isNull()?null:integer(row);
            var time=start.plusSeconds(step++);
            var config=new CampaignConfig("registration.completed",100L,2,start,start.plusSeconds(3600),
                    null,null,List.of(),null,null,null,maximum);
            var app=new PersistentCampaignAdministration(new SqliteCampaignRepository(db),(actor,id,action)->actor.equals("ops"),
                    Clock.fixed(time,ZoneOffset.UTC),Set.of("registration.completed"));
            if (version==0) {
                app.createDraft("welcome",config,"ops","draft");
            } else {
                app.saveDraft("welcome",config,version,"ops","edit");
            }
            version++;
            var preview=app.preview("welcome",version,"ops");
            try {
                var published=app.publish("welcome",version,"ops","publish");
                version++;
                result.add("PUBLISHED:"+published.number());
            } catch (CampaignException ex) {
                result.add(String.join(",",preview.problems())+":"+ex.code());
            }
            assertEquals(version,new SqliteCampaignRepository(db).find("welcome").orElseThrow().version());
        }
        var c=new SqliteCampaignRepository(db).find("welcome").orElseThrow();
        var history=c.revisions().stream().map(r->r.config().budgetMaximumUnits()==null?"UNLIMITED":r.config().budgetMaximumUnits().toString()).toList();
        assertEquals(strings(scenario.then().required("results")),result);
        assertEquals(strings(scenario.then().required("history")),history);
    }
    private static List<String> strings(JsonNode node) {
        var result=new ArrayList<String>();
        for (var row:array(node)) {
            if (!row.isTextual()) {
                throw new IllegalArgumentException("Expected text");
            }
            result.add(row.textValue());
        }
        return result;
    }
    private static JsonNode array(JsonNode node) {
        if (!node.isArray()) {
            throw new IllegalArgumentException("Expected array");
        }
        return node;
    }
    private static long integer(JsonNode node) {
        if (!node.isIntegralNumber() || !node.canConvertToLong()) {
            throw new IllegalArgumentException("Expected signed 64-bit integer");
        }
        return node.longValue();
    }
    private static void fields(JsonNode node,String... names) {
        var keys=new HashSet<String>();
        node.fieldNames().forEachRemaining(keys::add);
        if (!node.isObject() || !keys.equals(Set.of(names))) {
            throw new IllegalArgumentException("Unexpected fields");
        }
    }
}
