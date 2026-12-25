package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.valuetodays.points.domain.OwnerRef;
import io.github.valuetodays.points.domain.Quantity;
import io.github.valuetodays.points.recharge.domain.Money;
import io.github.valuetodays.points.recharge.domain.RechargeException;
import io.github.valuetodays.points.recharge.domain.RechargeOrder;
import io.github.valuetodays.points.recharge.domain.RechargePackage;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class RechargeOrderScenarios {
    private static void fields(JsonNode node, String... names) {
        if (node == null || !node.isObject()) {
            throw new IllegalArgumentException("Expected object");
        }
        var actual = new HashSet<String>();
        node.fieldNames().forEachRemaining(actual::add);
        if (!actual.equals(Set.of(names))) {
            throw new IllegalArgumentException("Unexpected fields");
        }
    }

    private static long integer(JsonNode node) {
        if (node == null || !node.isIntegralNumber() || !node.canConvertToLong()) {
            throw new IllegalArgumentException("Expected long");
        }
        return node.longValue();
    }

    private static String string(JsonNode node) {
        if (node == null || !node.isTextual()) {
            throw new IllegalArgumentException("Expected text");
        }
        return node.textValue();
    }

    static void execute(ScenarioRunner.Scenario scenario) {
        var given = scenario.given();
        fields(given, "currency", "moneyUnits", "moneyScale", "pointUnits", "pointScale", "steps");
        fields(scenario.then(), "results");
        if (!given.get("steps").isArray() || !scenario.then().get("results").isArray()) {
            throw new IllegalArgumentException("Expected arrays");
        }
        var actual = new ArrayList<String>();
        var expected = new ArrayList<String>();
        scenario.then().get("results").forEach(n -> expected.add(string(n)));
        var orders = new HashMap<String, RechargeOrder>();
        RechargePackage offer;
        try {
            offer = RechargePackage.create("p", "CNY", 2,
                    new Money(string(given.get("currency")), integer(given.get("moneyUnits")),
                            Math.toIntExact(integer(given.get("moneyScale")))),
                    new Quantity(integer(given.get("pointUnits")), Math.toIntExact(integer(given.get("pointScale")))));
            actual.add("PACKAGE_CREATED");
        } catch (RechargeException e) {
            actual.add(e.code());
            if (!given.get("steps").isEmpty()) {
                throw new IllegalArgumentException("Invalid package fixture requires empty steps");
            }
            assertEquals(expected, actual, scenario.id());
            return;
        }
        for (var step : given.get("steps")) {
            try {
                switch (string(step.get("op"))) {
                    case "order" -> {
                        fields(step, "op", "id", "at");
                        String id = string(step.get("id"));
                        if (orders.containsKey(id)) {
                            throw new IllegalArgumentException("Duplicate order fixture");
                        }
                        var o = RechargeOrder.create(id, offer, new OwnerRef("user", "u"), "a",
                                Instant.EPOCH.plusSeconds(integer(step.get("at"))), Duration.ofSeconds(1800));
                        orders.put(id, o);
                        actual.add("ORDER:" + o.price().units() + ":" + o.points().units());
                    }
                    case "revise" -> {
                        fields(step, "op", "moneyUnits", "pointUnits");
                        offer = offer.revise(new Money(offer.price().currency(), integer(step.get("moneyUnits")), offer.price().scale()),
                                new Quantity(integer(step.get("pointUnits")), offer.points().scale()));
                        actual.add("REVISED");
                    }
                    case "disable" -> {
                        fields(step, "op");
                        offer = offer.withEnabled(false);
                        actual.add("DISABLED");
                    }
                    case "inspect" -> {
                        fields(step, "op", "id");
                        var o = orders.get(string(step.get("id")));
                        actual.add("SNAPSHOT:" + o.price().units() + ":" + o.points().units() + ":" + o.expiresAt().getEpochSecond());
                    }
                    case "status" -> {
                        fields(step, "op", "id", "at");
                        var o = orders.get(string(step.get("id")));
                        actual.add(o.statusAt(Instant.EPOCH.plusSeconds(integer(step.get("at")))).name());
                    }
                    case "cancel" -> {
                        fields(step, "op", "id", "at");
                        String id = string(step.get("id"));
                        var o = orders.get(id).cancel(Instant.EPOCH.plusSeconds(integer(step.get("at"))));
                        orders.put(id, o);
                        actual.add("CANCELLED:" + o.cancelledAt().getEpochSecond());
                    }
                    default -> throw new IllegalArgumentException("Unknown fixture operation");
                }
            } catch (RechargeException e) {
                actual.add(e.code());
            }
        }
        assertEquals(expected, actual, scenario.id());
    }
}
