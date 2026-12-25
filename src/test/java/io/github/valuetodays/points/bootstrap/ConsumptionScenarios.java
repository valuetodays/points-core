package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.valuetodays.points.application.*;
import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.infrastructure.*;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import static org.junit.jupiter.api.Assertions.*;

final class ConsumptionScenarios {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    static void execute(ScenarioRunner.Scenario scenario, Path db) {
        fields(scenario.given(), "steps");
        fields(scenario.then(), "results");
        var foundation = new SqliteFoundationStore(db);
        for (String id : List.of("a", "b")) {
            foundation.insertAccount(new PointsAccount(id, new OwnerRef("external", id), 0));
        }
        var results = new ArrayList<String>();
        for (var step : array(scenario.given(), "steps")) {
            Instant at = Instant.parse(string(step, "at"));
            String operation = string(step, "op");
            String account = string(step, "account");
            var policy = DeductionPolicy.DEFAULT;
            if ("consume".equals(operation)) {
                policy = switch (string(step, "policy")) {
                    case "v1" -> DeductionPolicy.DEFAULT;
                    case "v2" -> new DeductionPolicy("v2", Map.of("paid", 0), 1);
                    default -> throw new IllegalArgumentException("Unknown policy fixture");
                };
            }
            var svc = new GrantService(new SqliteGrantStore(db), Clock.fixed(at, ZoneOffset.UTC), policy);
            try {
                switch (operation) {
                    case "grant" -> {
                        fields(step, "op", "at", "account", "key", "items");
                        String key = string(step, "key");
                        var prior = svc.findGrant("caller", key);
                        var items = new ArrayList<GrantItem>();
                        for (var i : array(step, "items")) {
                            fields(i, "label", "units", "nature", "start", "end", "scope");
                            var scope = UsageScope.ANY;
                            if (!i.get("scope").isNull()) {
                                var values = new ArrayList<String>();
                                for (var code : array(i, "scope")) {
                                    if (!code.isTextual()) {
                                        throw new IllegalArgumentException("Expected textual scope");
                                    }
                                    values.add(code.textValue());
                                }
                                scope = UsageScope.only(values);
                            }
                            items.add(new GrantItem(string(i, "nature"), new SourceRef("external", "award", string(i, "label")),
                                    quantity(i, "units", 0), new ValidityIntent(time(i, "start"), time(i, "end")), scope));
                        }
                        var receipt = svc.grant(new GrantRequest("caller", key, account, items));
                        prior.ifPresent(p -> assertEquals(p, receipt));
                        assertEquals(receipt, svc.findGrant("caller", key).orElseThrow());
                        results.add((prior.isPresent() ? "GR:" : "G:") + receipt.balanceAfter().units());
                    }
                    case "consume" -> {
                        fields(step, "op", "at", "account", "key", "units", "purpose", "source", "scale", "policy");
                        String key = string(step, "key");
                        var prior = svc.findConsumption("caller", key);
                        if (!step.path("scale").isIntegralNumber() || !step.path("scale").canConvertToInt()) {
                            throw new IllegalArgumentException("Expected integer scale");
                        }
                        int scale = step.get("scale").intValue();
                        var receipt = svc.consume(new ConsumptionRequest("caller", key, account,
                                quantity(step, "units", scale), nullableText(step, "purpose"),
                                new SourceRef("external", "order", string(step, "source"))));
                        prior.ifPresent(p -> assertEquals(p, receipt));
                        assertEquals(receipt, svc.findConsumption("caller", key).orElseThrow());
                        var labels = labels(svc, account);
                        String detail = receipt.allocations().stream().map(a -> labels.get(a.batchId()) + "=" + a.quantity().units())
                                .collect(Collectors.joining(","));
                        results.add((prior.isPresent() ? "CR:" : "C:") + receipt.balanceAfter().units() + ":"
                                + receipt.eligibleAfter().units() + ":" + receipt.policyVersion() + ":" + detail);
                    }
                    case "eligible" -> {
                        fields(step, "op", "at", "account", "purpose");
                        var quote = svc.eligibleBalance(account, nullableText(step, "purpose"));
                        assertEquals(quote.available(), svc.balance(account));
                        results.add("Q:" + quote.available().units() + ":" + quote.eligible().units());
                    }
                    case "snapshot" -> {
                        fields(step, "op", "at", "account");
                        var snap = svc.snapshot(account);
                        var rows = new ArrayList<String>();
                        for (var a : snap.assets()) {
                            assertEquals(a.batch().originalQuantity(), a.consumed().add(a.pending()).add(a.available()).add(a.expired()));
                            assertTrue(a.registeredExpired().units() <= a.expired().units());
                            rows.add(a.batch().source().reference() + "=" + a.consumed().units() + "/" + a.pending().units()
                                    + "/" + a.available().units() + "/" + a.expired().units() + "/" + a.registeredExpired().units());
                        }
                        Collections.sort(rows);
                        results.add("S:" + snap.available().units() + ":" + snap.pending().units() + ":" + String.join(",", rows));
                    }
                    case "expire" -> {
                        fields(step, "op", "at", "account", "key");
                        String key = string(step, "key");
                        var prior = svc.findExpiration("caller", key);
                        var receipt = svc.expire(new ExpirationRequest("caller", key, account));
                        prior.ifPresent(p -> assertEquals(p, receipt));
                        var labels = labels(svc, account);
                        assertEquals(receipt, svc.findExpiration("caller", key).orElseThrow());
                        results.add((prior.isPresent() ? "ER:" : "E:") + receipt.batches().stream()
                                .map(b -> labels.get(b.batchId()) + "=" + b.quantity().units()).sorted().collect(Collectors.joining(",")));
                    }
                    default -> throw new IllegalArgumentException("Unknown consumption step");
                }
            } catch (DomainException ex) {
                results.add(ex.code());
            }
        }
        assertEquals(array(scenario.then(), "results"), MAPPER.valueToTree(results), scenario.id());
    }

    private static Map<String, String> labels(GrantService svc, String account) {
        return svc.assets(account).stream().collect(Collectors.toMap(AssetBatch::id, b -> b.source().reference()));
    }

    private static Quantity quantity(JsonNode node, String field, int scale) {
        String input = string(node, field);
        if (!input.matches("0|[1-9][0-9]*")) {
            throw new IllegalArgumentException("Expected canonical unsigned units");
        }
        return new Quantity(Long.parseLong(input), scale);
    }

    private static Instant time(JsonNode node, String field) {
        return node.get(field).isNull() ? null : OffsetDateTime.parse(string(node, field)).toInstant();
    }

    private static String nullableText(JsonNode node, String field) {
        if (node.path(field).isNull()) {
            return null;
        }
        if (!node.path(field).isTextual()) {
            throw new IllegalArgumentException("Expected text or null");
        }
        return node.get(field).textValue();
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
