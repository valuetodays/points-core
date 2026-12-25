package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.valuetodays.points.marketing.domain.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class RewardSelectionScenarios {
    private RewardSelectionScenarios() {}
    static void execute(ScenarioRunner.Scenario scenario) {
        var given=scenario.given();
        fields(given,Set.of("candidates"));
        fields(scenario.then(),Set.of("selected"));
        var rows=given.required("candidates");
        if (!rows.isArray()) {
            throw new IllegalArgumentException("Expected array of qualified candidates");
        }
        var candidates=new ArrayList<RewardSelector.Candidate>();
        for (var row:rows) {
            fields(row,Set.of("campaign","group","priority"));
            var group=row.required("group");
            var priority=row.required("priority");
            if (!priority.isIntegralNumber() || !priority.canConvertToInt()) {
                throw new IllegalArgumentException("Expected signed 32-bit priority");
            }
            candidates.add(new RewardSelector.Candidate(new BusinessEvent.FactIdentity("payments","fact"),
                    "beneficiary",text(row.required("campaign")),group.isNull()?null:text(group),priority.intValue()));
        }
        var expected=new ArrayList<String>();
        var selected=scenario.then().required("selected");
        if (!selected.isArray()) {
            throw new IllegalArgumentException("Expected selected IDs");
        }
        for (var id:selected) {
            expected.add(text(id));
        }
        assertEquals(expected,new RewardSelector().select(candidates).stream().map(RewardSelector.Candidate::campaignId).toList());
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
