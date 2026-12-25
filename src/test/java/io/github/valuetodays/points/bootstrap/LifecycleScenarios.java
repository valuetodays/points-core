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

final class LifecycleScenarios {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    static void execute(ScenarioRunner.Scenario scenario, Path db) {
        fields(scenario.given(), "steps");
        fields(scenario.then(), "results");
        var foundation = new SqliteFoundationStore(db);
        foundation.insertAccount(new PointsAccount("a", new OwnerRef("external", "one"), 0));
        var results = new ArrayList<String>();
        for (var step : array(scenario.given(), "steps")) {
            Instant at = Instant.parse(string(step, "at"));
            var svc = new GrantService(new SqliteGrantStore(db), Clock.fixed(at, ZoneOffset.UTC));
            String account = string(step, "account");
            try {
                switch (string(step, "op")) {
                    case "grant" -> {
                        fields(step, "op", "at", "account", "key", "items");
                        String key = string(step, "key");
                        var prior = svc.findGrant("caller", key);
                        var items = new ArrayList<GrantItem>();
                        for (var i : array(step, "items")) {
                            fields(i, "units", "start", "end");
                            items.add(new GrantItem("gift", new SourceRef("external", "award", "same"),
                                    new Quantity(Long.parseLong(string(i, "units")), 0),
                                    new ValidityIntent(time(i, "start"), time(i, "end"))));
                        }
                        var receipt = svc.grant(new GrantRequest("caller", key, account, items));
                        if (prior.isPresent()) {
                            assertEquals(prior.get(), receipt);
                        }
                        assertEquals(receipt, svc.findGrant("caller", key).orElseThrow());
                        results.add((prior.isPresent() ? "REPLAY:" : "APPLIED:") + receipt.balanceAfter().units());
                    }
                    case "query" -> {
                        fields(step, "op", "at", "account");
                        var snapshot = svc.snapshot(account);
                        long expired = snapshot.assets().stream().filter(a -> a.state() == AssetState.EXPIRED).count();
                        long registered = snapshot.assets().stream().filter(a -> a.registeredAt() != null).count();
                        assertEquals(snapshot.available(), svc.balance(account));
                        results.add("BALANCE:" + snapshot.available().units() + ":" + snapshot.pending().units() + ":" + expired + ":" + registered);
                    }
                    case "expire" -> {
                        fields(step, "op", "at", "account", "key");
                        String key = string(step, "key");
                        var prior = svc.findExpiration("caller", key);
                        var receipt = svc.expire(new ExpirationRequest("caller", key, account));
                        if (prior.isPresent()) {
                            assertEquals(prior.get(), receipt);
                        }
                        assertEquals(receipt, svc.findExpiration("caller", key).orElseThrow());
                        results.add((prior.isPresent() ? "EXPIRE_REPLAY:" : "EXPIRED:") + receipt.batches().size());
                    }
                    default -> throw new IllegalArgumentException("Unknown lifecycle step");
                }
            } catch (DomainException e) {
                results.add(e.code());
            }
        }
        assertEquals(array(scenario.then(), "results"), MAPPER.valueToTree(results), scenario.id());
    }

    private static Instant time(JsonNode node, String field) {
        return node.get(field).isNull() ? null : OffsetDateTime.parse(string(node, field)).toInstant();
    }

    private static void fields(JsonNode node, String... expected) {
        var actual = new HashSet<String>();
        node.fieldNames().forEachRemaining(actual::add);
        if (!node.isObject() || !actual.equals(Set.of(expected))) {
            throw new IllegalArgumentException("Unexpected fields: " + actual);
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
            throw new IllegalArgumentException("Expected string: " + field);
        }
        return node.get(field).textValue();
    }
}
