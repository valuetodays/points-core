package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.valuetodays.points.marketing.domain.*;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class CampaignMatchScenarios {
    private CampaignMatchScenarios() {}

    static void execute(ScenarioRunner.Scenario scenario) {
        fields(scenario.given(),Set.of("campaigns","event"));
        fields(scenario.then(),Set.of("results"));
        var campaigns=new ArrayList<Campaign>();
        for (var spec:array(scenario.given().required("campaigns"))) {
            fields(spec,Set.of("id","operations"));
            var c=new Campaign(text(spec.required("id")));
            for (var operation:array(spec.required("operations"))) {
                var kind=text(operation.required("op"));
                var at=Instant.parse(text(operation.required("at")));
                switch (kind) {
                    case "publish" -> {
                        fields(operation,Set.of("op","at","type","units","start","end"));
                        var units=operation.required("units");
                        if (!units.isIntegralNumber() || !units.canConvertToLong()) {
                            throw new IllegalArgumentException("Expected 64-bit units");
                        }
                        c.saveDraft(new CampaignConfig(text(operation.required("type")),units.longValue(),0,
                                Instant.parse(text(operation.required("start"))),Instant.parse(text(operation.required("end")))),
                                c.version(),at,"ops","draft");
                        c.publish(c.version(),at,"ops","publish");
                    }
                    case "pause","resume","end" -> {
                        fields(operation,Set.of("op","at"));
                        switch(kind) {
                            case "pause" -> c.pause(c.version(),at,"ops","pause");
                            case "resume" -> c.resume(c.version(),at,"ops","resume");
                            case "end" -> c.end(c.version(),at,"ops","end");
                            default -> throw new IllegalStateException();
                        }
                    }
                    default -> throw new IllegalArgumentException("Unknown operation");
                }
            }
            campaigns.add(c);
        }
        var event=scenario.given().required("event");
        fields(event,Set.of("type","occurredAt","receivedAt"));
        var received=Instant.parse(text(event.required("receivedAt")));
        var receipt=new EventReceipt(new BusinessEvent(new BusinessEvent.MessageIdentity("source","m"),
                new BusinessEvent.FactIdentity("domain","f"),text(event.required("type")),1,
                Instant.parse(text(event.required("occurredAt"))),received,"subject","beneficiary","account",Map.of()),received);
        var actual=new CampaignEventMatcher().evaluate(receipt,campaigns).stream().map(match->
                match.campaignId()+":"+match.outcome().name()+":"+match.eventRevision().map(r->Long.toString(r.number())).orElse("-")
                +":"+match.eventStatus().name()+":"+match.receiptStatus().name()).toList();
        var expected=new ArrayList<String>();
        for (var result:array(scenario.then().required("results"))) {
            expected.add(text(result));
        }
        assertEquals(expected,actual);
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
        var actual=new HashSet<String>();
        node.fieldNames().forEachRemaining(actual::add);
        if (!node.isObject() || !actual.equals(expected)) {
            throw new IllegalArgumentException("Unexpected fields "+actual);
        }
    }
}
