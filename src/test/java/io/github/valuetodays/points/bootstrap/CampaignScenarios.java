package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.valuetodays.points.marketing.domain.Campaign;
import io.github.valuetodays.points.marketing.domain.CampaignConfig;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class CampaignScenarios {
    private CampaignScenarios() {}

    static void execute(ScenarioRunner.Scenario scenario) {
        var given = scenario.given();
        fields(given, Set.of("startsAt", "endsAt", "publishedAt", "queryAt"));
        fields(scenario.then(), Set.of("status", "publishedRevision"));
        var config = new CampaignConfig("registration.completed", 100L, 0,
                time(given, "startsAt"), time(given, "endsAt"));
        Instant publishedAt = time(given, "publishedAt");
        var campaign = new Campaign(scenario.id());
        campaign.saveDraft(config, 0, publishedAt);
        campaign.publish(1, publishedAt, "operator-a", "scenario");
        Instant at = time(given, "queryAt");
        var status = scenario.then().required("status");
        var revision = scenario.then().required("publishedRevision");
        if (!status.isTextual() || !revision.isBoolean()) {
            throw new IllegalArgumentException("Invalid expected result");
        }
        assertEquals(status.textValue(), campaign.statusAt(at).name());
        assertEquals(revision.booleanValue(), campaign.revisionAt(at).isPresent());
    }

    private static Instant time(JsonNode node, String field) {
        var value = node.required(field);
        if (!value.isTextual()) {
            throw new IllegalArgumentException("Expected ISO-8601 timestamp");
        }
        return Instant.parse(value.textValue());
    }

    private static void fields(JsonNode node, Set<String> expected) {
        var actual = new HashSet<String>();
        node.fieldNames().forEachRemaining(actual::add);
        if (!node.isObject() || !actual.equals(expected)) {
            throw new IllegalArgumentException("Unexpected fields " + actual);
        }
    }
}
