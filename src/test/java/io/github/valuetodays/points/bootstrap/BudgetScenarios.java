package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.valuetodays.points.domain.Quantity;
import io.github.valuetodays.points.marketing.domain.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class BudgetScenarios {
    static void execute(ScenarioRunner.Scenario scenario) {
        var given=scenario.given();
        fields(given,"maximum","scale","requested","history");
        fields(scenario.then(),"result");
        var maximum=given.required("maximum");
        int scale=Math.toIntExact(integer(given.required("scale")));
        var history=new ArrayList<BudgetEvaluator.Occupation>();
        var rows=given.required("history");
        if (!rows.isArray()) {
            throw new IllegalArgumentException("Expected history array");
        }
        for (var row:rows) {
            fields(row,"units","state");
            history.add(new BudgetEvaluator.Occupation(new Quantity(integer(row.required("units")),scale),
                    FrequencyParticipation.State.valueOf(text(row.required("state")))));
        }
        String result;
        try {
            var assessment=new BudgetEvaluator().assess(maximum.isNull()?null:integer(maximum),scale,
                    new Quantity(integer(given.required("requested")),scale),history);
            result=assessment.used()+":"+(assessment.remaining()==null?"UNLIMITED":assessment.remaining())+":"
                    +(assessment.available()?"AVAILABLE":"BUDGET_INSUFFICIENT");
        } catch (CampaignException ex) {
            result=ex.code();
        }
        assertEquals(text(scenario.then().required("result")),result);
    }

    private static void fields(JsonNode node,String... names) {
        var keys=new HashSet<String>();
        node.fieldNames().forEachRemaining(keys::add);
        if (!node.isObject() || !keys.equals(Set.of(names))) {
            throw new IllegalArgumentException("Unexpected fields "+keys);
        }
    }
    private static long integer(JsonNode node) {
        if (!node.isIntegralNumber() || !node.canConvertToLong()) {
            throw new IllegalArgumentException("Expected signed 64-bit integer");
        }
        return node.longValue();
    }
    private static String text(JsonNode node) {
        if (!node.isTextual()) {
            throw new IllegalArgumentException("Expected text");
        }
        return node.textValue();
    }
}
