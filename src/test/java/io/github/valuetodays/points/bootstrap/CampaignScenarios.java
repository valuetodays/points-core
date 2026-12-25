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

    static void lifecycle(ScenarioRunner.Scenario scenario) {
        var given = scenario.given();
        fields(given, Set.of("startsAt", "endsAt", "publishedAt", "operations", "queries"));
        fields(scenario.then(), Set.of("statuses"));
        var config = new CampaignConfig("registration.completed", 100L, 0,
                time(given, "startsAt"), time(given, "endsAt"));
        var campaign = new Campaign(scenario.id());
        Instant publishedAt = time(given, "publishedAt");
        campaign.saveDraft(config, 0, publishedAt);
        campaign.publish(1, publishedAt, "publisher", "scenario");
        var operations = given.required("operations");
        var queries = given.required("queries");
        var statuses = scenario.then().required("statuses");
        if (!operations.isArray() || !queries.isArray() || !statuses.isArray() || queries.size() != statuses.size()) {
            throw new IllegalArgumentException("Invalid lifecycle scenario arrays");
        }
        for (var operation : operations) {
            fields(operation, Set.of("action", "at"));
            var at = time(operation, "at");
            switch (operation.required("action").asText()) {
                case "pause" -> campaign.pause(campaign.version(), at, "ops", "scenario");
                case "resume" -> campaign.resume(campaign.version(), at, "ops", "scenario");
                case "end" -> campaign.end(campaign.version(), at, "ops", "scenario");
                default -> throw new IllegalArgumentException("Unknown lifecycle action");
            }
        }
        for (int i = 0; i < queries.size(); i++) {
            if (!queries.get(i).isTextual() || !statuses.get(i).isTextual()) {
                throw new IllegalArgumentException("Invalid lifecycle query");
            }
            assertEquals(statuses.get(i).textValue(), campaign.statusAt(Instant.parse(queries.get(i).textValue())).name());
        }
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
