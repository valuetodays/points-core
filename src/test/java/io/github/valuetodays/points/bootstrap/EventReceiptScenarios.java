package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.valuetodays.points.marketing.application.*;
import io.github.valuetodays.points.marketing.domain.*;
import io.github.valuetodays.points.marketing.infrastructure.SqliteEventReceiptRepository;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class EventReceiptScenarios {
    private EventReceiptScenarios() {}

    static void execute(ScenarioRunner.Scenario scenario, Path db) {
        fields(scenario.given(),Set.of("steps"));
        fields(scenario.then(),Set.of("results"));
        var steps = scenario.given().required("steps");
        var results = scenario.then().required("results");
        if (!steps.isArray() || !results.isArray() || steps.isEmpty() || steps.size()!=results.size()) {
            throw new IllegalArgumentException("Invalid sequence");
        }
        var actual = new ArrayList<String>();
        var expected = new ArrayList<String>();
        var schema = new EventSchema("payment.confirmed",1,"payments",Map.of("units",new EventSchema.Field(EventSchema.Kind.INTEGER,true)));
        for (var step:steps) {
            fields(step,Set.of("source","message","fact","units","now"));
            var amount = step.required("units");
            if (!amount.isIntegralNumber() || !amount.canConvertToLong()) {
                throw new IllegalArgumentException("Expected signed 64-bit integer");
            }
            var clock = Clock.fixed(Instant.parse(text(step.required("now"))),ZoneOffset.UTC);
            var service = new PersistentEventIntake(new BusinessEventValidator((source,event)->!source.equals("untrusted"),clock,List.of(schema)),
                    new SqliteEventReceiptRepository(db,clock));
            var input = new EventSubmission(text(step.required("message")),"payments",text(step.required("fact")),
                    "payment.confirmed",1,Instant.parse("2026-12-25T00:00:00Z"),"subject","beneficiary","account",Map.of("units",amount.longValue()));
            try {
                var result = service.receive(text(step.required("source")),input);
                var original = result.receipt().event();
                actual.add(result.disposition().name()+":"+original.message().source()+":"+original.message().eventId()
                        +":"+original.attributes().get("units")+":"+result.receipt().receivedAt());
            } catch (EventException ex) {
                actual.add(ex.code());
            }
        }
        for (var result:results) {
            expected.add(text(result));
        }
        assertEquals(expected,actual);
    }

    private static String text(JsonNode node) {
        if (!node.isTextual() || node.textValue().isBlank()) {
            throw new IllegalArgumentException("Expected nonblank text");
        }
        return node.textValue();
    }

    private static void fields(JsonNode node,Set<String> expected) {
        var actual = new HashSet<String>();
        node.fieldNames().forEachRemaining(actual::add);
        if (!node.isObject() || !actual.equals(expected)) {
            throw new IllegalArgumentException("Unexpected fields "+actual);
        }
    }
}
