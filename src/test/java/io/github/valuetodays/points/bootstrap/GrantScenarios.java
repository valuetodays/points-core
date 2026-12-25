package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.valuetodays.points.application.*;
import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.infrastructure.*;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class GrantScenarios {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-25T00:00:00Z"), ZoneOffset.UTC);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    static void execute(ScenarioRunner.Scenario scenario, Path db) {
        fields(scenario.given(), "accounts", "requests");
        fields(scenario.then(), "results", "balances", "assetCounts");
        var foundation = new SqliteFoundationStore(db);
        var ids = new ArrayList<String>();
        for (var a : array(scenario.given(), "accounts")) {
            fields(a, "id", "ownerType", "ownerId", "scale");
            String id = string(a, "id");
            foundation.insertAccount(new PointsAccount(id,
                    new OwnerRef(string(a, "ownerType"), string(a, "ownerId")), integer(a, "scale")));
            ids.add(id);
        }
        var svc = new GrantService(new SqliteGrantStore(db), CLOCK);
        var results = new ArrayList<String>();
        for (var r : array(scenario.given(), "requests")) {
            fields(r, "caller", "requestId", "accountId", "items");
            String caller = string(r, "caller");
            String key = string(r, "requestId");
            var prior = svc.findGrant(caller, key);
            try {
                var items = new ArrayList<GrantItem>();
                for (var i : array(r, "items")) {
                    fields(i, "nature", "sourceDomain", "sourceType", "sourceReference", "units", "scale");
                    String units = string(i, "units");
                    if (!units.matches("0|[1-9][0-9]*")) {
                        throw new IllegalArgumentException("Expected canonical unsigned minimum units");
                    }
                    items.add(new GrantItem(string(i, "nature"), new SourceRef(string(i, "sourceDomain"),
                            string(i, "sourceType"), string(i, "sourceReference")),
                            new Quantity(Long.parseLong(units), integer(i, "scale"))));
                }
                var receipt = svc.grant(new GrantRequest(caller, key, string(r, "accountId"), items));
                if (prior.isPresent()) {
                    assertEquals(prior.get(), receipt);
                    results.add("REPLAY");
                } else {
                    results.add("APPLIED");
                }
                assertEquals(receipt, svc.findGrant(caller, key).orElseThrow());
            } catch (DomainException ex) {
                results.add(ex.code());
                assertEquals(prior, svc.findGrant(caller, key));
            }
        }
        var reopened = new GrantService(new SqliteGrantStore(db), CLOCK);
        var balances = ids.stream().map(id -> Long.toString(reopened.balance(id).units())).toList();
        var counts = ids.stream().map(id -> reopened.assets(id).size()).toList();
        assertEquals(array(scenario.then(), "results"), MAPPER.valueToTree(results), scenario.id());
        assertEquals(array(scenario.then(), "balances"), MAPPER.valueToTree(balances), scenario.id());
        assertEquals(array(scenario.then(), "assetCounts"), MAPPER.valueToTree(counts), scenario.id());
    }

    private static void fields(JsonNode node, String... expected) {
        var actual = new HashSet<String>();
        node.fieldNames().forEachRemaining(actual::add);
        if (!node.isObject() || !actual.equals(Set.of(expected))) {
            throw new IllegalArgumentException("Unexpected object fields: " + actual);
        }
    }

    private static JsonNode array(JsonNode node, String field) {
        if (!node.path(field).isArray()) {
            throw new IllegalArgumentException("Expected array: " + field);
        }
        return node.get(field);
    }

    private static String string(JsonNode node, String field) {
        if (!node.path(field).isTextual() || node.path(field).textValue().isBlank()) {
            throw new IllegalArgumentException("Expected nonblank text: " + field);
        }
        return node.get(field).textValue();
    }

    private static int integer(JsonNode node, String field) {
        if (!node.path(field).isIntegralNumber() || !node.path(field).canConvertToInt()) {
            throw new IllegalArgumentException("Expected integer: " + field);
        }
        return node.get(field).intValue();
    }
}
