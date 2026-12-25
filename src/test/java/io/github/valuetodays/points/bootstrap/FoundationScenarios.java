package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.infrastructure.SqliteFoundationStore;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

final class FoundationScenarios {
    private FoundationScenarios() {}

    static boolean handles(String action) {
        return Set.of("quantity.parse", "quantity.add", "quantity.subtract", "foundation.persistBatch").contains(action);
    }

    static void execute(ScenarioRunner.Scenario s, Path db) {
        var action = s.when().get("action").asText();
        if ("foundation.persistBatch".equals(action)) {
            persistence(s, db);
            return;
        }
        var input = s.given();
        boolean parse = "quantity.parse".equals(action);
        fields(input, parse ? Set.of("scale", "amount") : Set.of("scale", "amount", "operand"));
        var expected = s.then();
        if (expected.has("error")) {
            fields(expected, Set.of("error"));
            var ex = assertThrows(DomainException.class, () -> calculate(action, input), s.id());
            assertEquals(text(expected, "error"), ex.code(), s.id());
            return;
        }
        fields(expected, Set.of("units", "decimal"));
        var result = calculate(action, input);
        assertEquals(text(expected, "units"), Long.toString(result.units()), s.id());
        assertEquals(text(expected, "decimal"), result.decimal(), s.id());
    }

    private static Quantity calculate(String action, JsonNode input) {
        int scale = scale(input);
        var a = Quantity.parse(scale, text(input, "amount"));
        return switch (action) {
            case "quantity.parse" -> a;
            case "quantity.add" -> a.add(Quantity.parse(scale, text(input, "operand")));
            case "quantity.subtract" -> a.subtract(Quantity.parse(scale, text(input, "operand")));
            default -> throw new IllegalArgumentException("Unknown foundation action");
        };
    }

    private static int scale(JsonNode n) {
        JsonNode value = n.get("scale");
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()) {
            throw new IllegalArgumentException("Expected integer scale");
        }
        return value.intValue();
    }

    private static void persistence(ScenarioRunner.Scenario s, Path db) {
        var g = s.given();
        fields(g, Set.of("accountId", "ownerType", "ownerId", "scale", "batchId", "nature", "sourceDomain", "sourceType", "sourceReference", "amount"));
        var expected = s.then();
        fields(expected, Set.of("accountId", "ownerType", "ownerId", "scale", "status", "batchId", "nature", "sourceDomain", "sourceType", "sourceReference", "units"));
        var account = new PointsAccount(text(g,"accountId"), new OwnerRef(text(g,"ownerType"), text(g,"ownerId")), scale(g));
        var batch = account.defineBatch(text(g,"batchId"), text(g,"nature"), new SourceRef(text(g,"sourceDomain"), text(g,"sourceType"), text(g,"sourceReference")), Quantity.parse(scale(g),text(g,"amount")));
        var store = new SqliteFoundationStore(db);
        store.insertAccount(account);
        store.insertOriginalBatch(batch);
        var reopened = new SqliteFoundationStore(db);
        var actualAccount = reopened.findAccount(text(expected,"accountId")).orElseThrow();
        var actualBatch = reopened.findBatch(text(expected,"batchId")).orElseThrow();
        assertEquals(text(expected,"ownerType"), actualAccount.owner().type());
        assertEquals(text(expected,"ownerId"), actualAccount.owner().id());
        assertEquals(scale(expected), actualAccount.scale());
        assertEquals(text(expected,"status"), actualAccount.status().name());
        assertEquals(actualAccount.id(), actualBatch.accountId());
        assertEquals(actualAccount.scale(), actualBatch.originalQuantity().scale());
        assertEquals(text(expected,"nature"), actualBatch.nature());
        assertEquals(text(expected,"sourceDomain"), actualBatch.source().domain());
        assertEquals(text(expected,"sourceType"), actualBatch.source().type());
        assertEquals(text(expected,"sourceReference"), actualBatch.source().reference());
        assertEquals(text(expected,"units"), Long.toString(actualBatch.originalQuantity().units()));
    }

    private static void fields(JsonNode n, Set<String> expected) {
        if (n == null || !n.isObject()) {
            throw new IllegalArgumentException("Expected object");
        }
        var keys = new HashSet<String>();
        n.fieldNames().forEachRemaining(keys::add);
        if (!keys.equals(expected)) {
            throw new IllegalArgumentException("Unexpected fields: " + keys);
        }
    }

    private static String text(JsonNode n, String key) {
        var value = n.get(key);
        if (value == null || !value.isTextual()) {
            throw new IllegalArgumentException("Expected string: " + key);
        }
        return value.textValue();
    }
}
