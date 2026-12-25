package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.valuetodays.points.marketing.domain.*;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class FrequencyScenarios {
    private FrequencyScenarios() {}

    static void execute(ScenarioRunner.Scenario scenario) {
        var given=scenario.given();
        fields(given,Set.of("period","maximum","zone","campaign","beneficiary","occurredAt","history"));
        var at=Instant.parse(text(given.required("occurredAt")));
        var event=new BusinessEvent(new BusinessEvent.MessageIdentity("source","m"),new BusinessEvent.FactIdentity("domain","candidate"),
                "login.completed",1,at,at,"subject",text(given.required("beneficiary")),"account",Map.of());
        var history=new ArrayList<FrequencyParticipation>();
        for (var row:array(given.required("history"))) {
            fields(row,Set.of("campaign","beneficiary","fact","occurredAt","state"));
            history.add(new FrequencyParticipation(text(row.required("campaign")),text(row.required("beneficiary")),
                    new BusinessEvent.FactIdentity("domain",text(row.required("fact"))),Instant.parse(text(row.required("occurredAt"))),
                    FrequencyParticipation.State.valueOf(text(row.required("state")))));
        }
        String result;
        try {
            var zone=given.required("zone");
            var policy=new FrequencyPolicy(FrequencyPolicy.Period.valueOf(text(given.required("period"))),
                    integer(given.required("maximum")),zone.isNull()?null:text(zone));
            var assessment=new FrequencyEvaluator().assess(text(given.required("campaign")),event,policy,history);
            result=assessment.bucketStart().map(Object::toString).orElse("-")+":"+assessment.used()+":"
                    +assessment.remaining()+":"+(assessment.available()?"AVAILABLE":"LIMIT_REACHED");
        } catch (CampaignException ex) {
            result=ex.code();
        } catch (EventException ex) {
            result=ex.code();
        }
        fields(scenario.then(),Set.of("result"));
        assertEquals(text(scenario.then().required("result")),result);
    }

    static void combined(ScenarioRunner.Scenario scenario) {
        var given=scenario.given();
        fields(given,Set.of("policies","campaign","beneficiary","occurredAt","history"));
        var at=Instant.parse(text(given.required("occurredAt")));
        var event=new BusinessEvent(new BusinessEvent.MessageIdentity("source","m"),new BusinessEvent.FactIdentity("domain","candidate"),
                "login.completed",1,at,at,"subject",text(given.required("beneficiary")),"account",Map.of());
        var history=new ArrayList<FrequencyParticipation>();
        for (var row:array(given.required("history"))) {
            fields(row,Set.of("campaign","beneficiary","fact","occurredAt","state"));
            history.add(new FrequencyParticipation(text(row.required("campaign")),text(row.required("beneficiary")),
                    new BusinessEvent.FactIdentity("domain",text(row.required("fact"))),Instant.parse(text(row.required("occurredAt"))),
                    FrequencyParticipation.State.valueOf(text(row.required("state")))));
        }
        var policies=new ArrayList<FrequencyPolicy>();
        for (var row:array(given.required("policies"))) {
            fields(row,Set.of("period","maximum","zone"));
            var zone=row.required("zone");
            policies.add(new FrequencyPolicy(FrequencyPolicy.Period.valueOf(text(row.required("period"))),
                    integer(row.required("maximum")),zone.isNull()?null:text(zone)));
        }
        var results=new FrequencyEvaluator().assessAll(text(given.required("campaign")),event,policies,history);
        fields(scenario.then(),Set.of("results","available"));
        var expected=new ArrayList<String>();
        for (var row:array(scenario.then().required("results"))) {
            expected.add(text(row));
        }
        assertEquals(expected,results.stream().map(r->r.period()+":"+r.used()+":"+r.remaining()).toList());
        var available=scenario.then().required("available");
        if (!available.isBoolean()) {
            throw new IllegalArgumentException("Expected boolean");
        }
        assertEquals(available.booleanValue(),results.stream().allMatch(FrequencyAssessment::available));
    }

    private static long integer(JsonNode node) {
        if (!node.isIntegralNumber() || !node.canConvertToLong()) {
            throw new IllegalArgumentException("Expected 64-bit integer");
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
            throw new IllegalArgumentException("Expected nonblank text");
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
