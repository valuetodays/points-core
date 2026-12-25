package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.valuetodays.points.marketing.application.PersistentCampaignAdministration;
import io.github.valuetodays.points.marketing.domain.CampaignConfig;
import io.github.valuetodays.points.marketing.domain.CampaignException;
import io.github.valuetodays.points.marketing.infrastructure.SqliteCampaignRepository;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

import static io.github.valuetodays.points.marketing.application.CampaignAuthorization.Action.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class PersistedCampaignScenarios {
    private PersistedCampaignScenarios() {}

    static void execute(ScenarioRunner.Scenario scenario, Path db) {
        fields(scenario.given(), Set.of("startsAt", "endsAt", "steps"));
        fields(scenario.then(), Set.of("results"));
        Instant starts = Instant.parse(text(scenario.given().required("startsAt")));
        Instant ends = Instant.parse(text(scenario.given().required("endsAt")));
        var steps = scenario.given().required("steps");
        var results = scenario.then().required("results");
        if (!steps.isArray() || !results.isArray() || steps.size() != results.size() || steps.isEmpty()) {
            throw new IllegalArgumentException("Invalid sequence");
        }
        var actual = new ArrayList<String>();
        for (var step : steps) {
            fields(step, Set.of("op", "actor", "version", "at", "units"));
            String op = text(step.required("op"));
            String actor = text(step.required("actor"));
            var versionNode = step.required("version");
            var unitsNode = step.required("units");
            if (!versionNode.isIntegralNumber() || !versionNode.canConvertToLong()
                    || !unitsNode.isIntegralNumber() || !unitsNode.canConvertToLong()) {
                throw new IllegalArgumentException("Expected integral version and units");
            }
            long version = versionNode.longValue();
            Instant at = Instant.parse(text(step.required("at")));
            var service = new PersistentCampaignAdministration(new SqliteCampaignRepository(db),
                    (who, id, action) -> who.equals("ops") || who.equals("reader") && (action == READ || action == PREVIEW),
                    Clock.fixed(at, ZoneOffset.UTC), Set.of("registration.completed"));
            String id = scenario.id();
            var config = new CampaignConfig("registration.completed", unitsNode.longValue(), 0, starts, ends);
            try {
                String output = switch (op) {
                    case "create" -> { service.createDraft(id, config, actor, "scenario"); yield "OK"; }
                    case "save" -> { service.saveDraft(id, config, version, actor, "scenario"); yield "OK"; }
                    case "publish" -> { service.publish(id, version, actor, "scenario"); yield "OK"; }
                    case "pause" -> { service.pause(id, version, actor, "scenario"); yield "OK"; }
                    case "resume" -> { service.resume(id, version, actor, "scenario"); yield "OK"; }
                    case "end" -> { service.end(id, version, actor, "scenario"); yield "OK"; }
                    case "read" -> {
                        var view = service.read(id, actor);
                        yield "READ:" + view.version() + ":" + view.status().name() + ":" + view.revisions().size()
                                + ":" + view.operations().size();
                    }
                    case "preview" -> {
                        var preview = service.preview(id, version, actor);
                        yield preview.valid() ? "PREVIEW:" + preview.proposedStatus().name()
                                : "PREVIEW:" + String.join(",", preview.problems());
                    }
                    default -> throw new IllegalArgumentException("Unsupported operation " + op);
                };
                actual.add(output);
            } catch (CampaignException ex) {
                actual.add(ex.code());
            }
        }
        var expected = new ArrayList<String>();
        for (var result : results) {
            expected.add(text(result));
        }
        assertEquals(expected, actual);
    }

    private static String text(JsonNode node) {
        if (!node.isTextual() || node.textValue().isBlank()) {
            throw new IllegalArgumentException("Expected nonblank text");
        }
        return node.textValue();
    }

    private static void fields(JsonNode node, Set<String> expected) {
        var actual = new HashSet<String>();
        node.fieldNames().forEachRemaining(actual::add);
        if (!node.isObject() || !actual.equals(expected)) {
            throw new IllegalArgumentException("Unexpected fields " + actual);
        }
    }
}
