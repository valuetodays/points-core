package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.valuetodays.points.marketing.application.*;
import io.github.valuetodays.points.marketing.domain.*;
import io.github.valuetodays.points.marketing.infrastructure.*;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class QualificationScenarios {
    private QualificationScenarios() {}
    private static final EventSchema SCHEMA=new EventSchema("payment.confirmed",1,"payments",Map.of(
            "units",new EventSchema.Field(EventSchema.Kind.INTEGER,true),
            "first",new EventSchema.Field(EventSchema.Kind.BOOLEAN,false)));

    static void execute(ScenarioRunner.Scenario scenario,Path db) {
        fields(scenario.given(),Set.of("steps"));
        fields(scenario.then(),Set.of("results"));
        var actual=new ArrayList<String>();
        var expected=new ArrayList<String>();
        for(var step:array(scenario.given().required("steps"))) {
            String op=text(step.required("op"));
            var at=Instant.parse(text(step.required("at")));
            var clock=Clock.fixed(at,ZoneOffset.UTC);
            if (op.equals("publish")) {
                fields(step,Set.of("op","at","id","version","condition"));
                var version=integer(step.required("version"));
                var rule=ConditionScenarios.condition(step.required("condition"));
                var config=new CampaignConfig("payment.confirmed",100L,0,Instant.EPOCH,Instant.EPOCH.plusSeconds(60),SCHEMA,rule);
                var admin=new PersistentCampaignAdministration(new SqliteCampaignRepository(db),(s,id,a)->true,
                        clock,Set.of("payment.confirmed"),List.of(SCHEMA));
                var id=text(step.required("id"));
                if (version==0) {
                    admin.createDraft(id,config,"ops","draft");
                } else {
                    admin.saveDraft(id,config,version,"ops","edit");
                }
                actual.add("PUBLISHED:"+admin.publish(id,version+1,"ops","publish").number());
            } else if (op.equals("receive")) {
                fields(step,Set.of("op","at","source","message","fact","units","first"));
                var attrs=new HashMap<String,Object>();
                attrs.put("units",integer(step.required("units")));
                var first=step.required("first");
                if (!first.isNull()) {
                    if (!first.isBoolean()) {
                        throw new IllegalArgumentException("Expected boolean");
                    }
                    attrs.put("first",first.booleanValue());
                }
                var input=new EventSubmission(text(step.required("message")),"payments",text(step.required("fact")),
                        "payment.confirmed",1,Instant.EPOCH,"s","b","account",attrs);
                var app=new PersistentQualificationIntake(new BusinessEventValidator((s,e)->!s.equals("untrusted"),clock,List.of(SCHEMA)),
                        new SqliteQualificationRepository(db,clock));
                try {
                    var result=app.receive(text(step.required("source")),input);
                    actual.add(result.disposition().name()+"|"+String.join(",",result.decisions().stream().map(d->
                            d.campaignId()+"@"+d.campaignVersion()+"/"+(d.eventRevision()==null?"-":d.eventRevision())+":"+d.outcome()
                                    +(d.reason()==null?"":":"+d.reason())).toList()));
                } catch (EventException ex) {
                    actual.add(ex.code());
                }
            } else {
                throw new IllegalArgumentException("Unknown operation");
            }
        }
        for(var result:array(scenario.then().required("results"))) {
            expected.add(text(result));
        }
        assertEquals(expected,actual);
    }
    private static long integer(JsonNode node) {
        if (!node.isIntegralNumber() || !node.canConvertToLong()) {
            throw new IllegalArgumentException("Expected signed 64-bit integer");
        }
        return node.longValue();
    }
    private static JsonNode array(JsonNode node) {
        if (!node.isArray()) {
            throw new IllegalArgumentException("Expected array");
        }
        return node;
    }
    private static String text(JsonNode node) {
        if (!node.isTextual() || node.textValue().isBlank()) {
            throw new IllegalArgumentException("Expected text");
        }
        return node.textValue();
    }
    private static void fields(JsonNode node,Set<String> expected) {
        var keys=new HashSet<String>();
        node.fieldNames().forEachRemaining(keys::add);
        if (!node.isObject() || !keys.equals(expected)) {
            throw new IllegalArgumentException("Unexpected fields "+keys);
        }
    }
}
