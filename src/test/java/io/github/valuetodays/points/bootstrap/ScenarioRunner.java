package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class ScenarioRunner {
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    record Scenario(String id, JsonNode given, JsonNode when, JsonNode then) {}

    private static void fields(JsonNode node, Set<String> expected) {
        if (node == null || !node.isObject()) {
            throw new IllegalArgumentException("Expected object");
        }
        var actual = new HashSet<String>();
        node.fieldNames().forEachRemaining(actual::add);
        if (!actual.equals(expected)) {
            throw new IllegalArgumentException("Unexpected fields: " + actual);
        }
    }

    private static String nonBlank(JsonNode node) {
        if (node == null || !node.isTextual() || node.textValue().isBlank()) {
            throw new IllegalArgumentException("Expected nonblank text");
        }
        return node.textValue();
    }

    static Scenario parse(String json) throws IOException {
        var root = MAPPER.readTree(json);
        fields(root, Set.of("schemaVersion", "id", "description", "given", "when", "then"));
        if (!root.path("schemaVersion").isIntegralNumber() || !root.path("schemaVersion").canConvertToInt() || root.path("schemaVersion").intValue() != 1) {
            throw new IllegalArgumentException("Unsupported schemaVersion");
        }
        nonBlank(root.get("description"));
        var action = root.get("when");
        fields(action, Set.of("action"));
        nonBlank(action.get("action"));
        if (!root.get("given").isObject() || !root.get("then").isObject()) {
            throw new IllegalArgumentException("Expected given/then objects");
        }
        return new Scenario(nonBlank(root.get("id")), root.get("given"), action, root.get("then"));
    }

    static List<Scenario> load(Path root) throws IOException {
        List<Path> paths;
        try (var stream = Files.walk(root)) {
            paths = stream.filter(Files::isRegularFile).filter(p -> p.toString().endsWith(".json")).sorted().toList();
        }
        if (paths.isEmpty()) {
            throw new IllegalArgumentException("No scenarios found");
        }
        var scenarios = new java.util.ArrayList<Scenario>();
        var identities = new HashSet<String>();
        for (Path path : paths) {
            var scenario = parse(Files.readString(path));
            if (!identities.add(scenario.id())) {
                throw new IllegalArgumentException("Duplicate scenario ID: " + scenario.id());
            }
            scenarios.add(scenario);
        }
        return List.copyOf(scenarios);
    }

    static void execute(Scenario scenario, Path db) throws Exception {
        String action = scenario.when().get("action").asText();
        if ("referral.firstRecharge".equals(action)) {
            ReferralFirstRechargeScenarios.execute(scenario,db);
            return;
        }
        if ("referral.persistedRegistration".equals(action)) {
            ReferralPersistenceScenarios.execute(scenario,db);
            return;
        }
        if ("referral.registration".equals(action)) {
            ReferralRegistrationScenarios.execute(scenario);
            return;
        }
        if ("recharge.marketing".equals(action)) {
            RechargeMarketingScenarios.execute(scenario,db);
            return;
        }
        if ("recharge.accountGate".equals(action)) {
            RechargeAccountScenarios.execute(scenario, db);
            return;
        }
        if ("recharge.persistedOrder".equals(action)) {
            RechargePersistenceScenarios.execute(scenario, db);
            return;
        }
        if ("recharge.orderLifecycle".equals(action)) {
            RechargeOrderScenarios.execute(scenario);
            return;
        }
        if ("reward.business".equals(action)) {
            RewardBusinessScenarios.execute(scenario,db);
            return;
        }
        if ("reward.fulfill".equals(action)) {
            RewardFulfillmentScenarios.execute(scenario,db);
            return;
        }
        if ("reward.concurrentIntake".equals(action)) {
            RewardConcurrencyScenarios.execute(scenario,db);
            return;
        }
        if ("reward.intake".equals(action) || "reward.outcome".equals(action)) {
            RewardIntakeScenarios.execute(scenario,db);
            return;
        }
        if ("campaign.budgetPublication".equals(action)) {
            CampaignBudgetScenarios.execute(scenario,db);
            return;
        }
        if ("budget.assess".equals(action)) {
            BudgetScenarios.execute(scenario);
            return;
        }
        if ("reward.plan".equals(action)) {
            RewardPlanScenarios.execute(scenario,db);
            return;
        }
        if ("reward.select".equals(action)) {
            RewardSelectionScenarios.execute(scenario);
            return;
        }
        if ("reward.terms".equals(action)) {
            RewardTermsScenarios.execute(scenario);
            return;
        }
        if ("campaign.rewardPublication".equals(action)) {
            CampaignRewardScenarios.execute(scenario,db);
            return;
        }
        if ("reward.calculate".equals(action)) {
            RewardScenarios.execute(scenario);
            return;
        }
        if ("frequency.assessAll".equals(action)) {
            FrequencyScenarios.combined(scenario);
            return;
        }
        if ("frequency.assess".equals(action)) {
            FrequencyScenarios.execute(scenario);
            return;
        }
        if ("qualification.sequence".equals(action)) {
            QualificationScenarios.execute(scenario, db);
            return;
        }
        if ("campaign.rulePublication".equals(action)) {
            CampaignRuleScenarios.execute(scenario, db);
            return;
        }
        if ("condition.evaluate".equals(action)) {
            ConditionScenarios.execute(scenario);
            return;
        }
        if ("campaign.match".equals(action)) {
            CampaignMatchScenarios.execute(scenario);
            return;
        }
        if ("event.receive".equals(action)) {
            EventReceiptScenarios.execute(scenario, db);
            return;
        }
        if ("event.validate".equals(action)) {
            BusinessEventScenarios.execute(scenario);
            return;
        }
        if ("campaign.persisted".equals(action)) {
            PersistedCampaignScenarios.execute(scenario, db);
            return;
        }
        if ("campaign.preview".equals(action)) {
            CampaignScenarios.preview(scenario);
            return;
        }
        if ("campaign.lifecycle".equals(action)) {
            CampaignScenarios.lifecycle(scenario);
            return;
        }
        if ("campaign.window".equals(action)) {
            CampaignScenarios.execute(scenario);
            return;
        }
        if ("reservation.sequence".equals(action) || "correction.sequence".equals(action) || "ledger.sequence".equals(action)) {
            ReservationScenarios.execute(scenario, db);
            return;
        }
        if ("consumption.sequence".equals(action)) {
            ConsumptionScenarios.execute(scenario, db);
            return;
        }
        if ("lifecycle.sequence".equals(action)) {
            LifecycleScenarios.execute(scenario, db);
            return;
        }
        if ("grant.sequence".equals(action)) {
            GrantScenarios.execute(scenario, db);
            return;
        }
        if (FoundationScenarios.handles(action)) {
            FoundationScenarios.execute(scenario, db);
            return;
        }
        if (!"bootstrap.sqliteRoundTrip".equals(action)) {
            throw new IllegalArgumentException("Unknown action");
        }
        fields(scenario.given(), Set.of("value"));
        fields(scenario.then(), Set.of("value"));
        JsonNode input = scenario.given().get("value");
        JsonNode expected = scenario.then().get("value");
        if (!input.isIntegralNumber() || !input.canConvertToLong() || !expected.isIntegralNumber() || !expected.canConvertToLong()) {
            throw new IllegalArgumentException("Expected signed 64-bit integer");
        }
        String url = "jdbc:sqlite:" + db.toAbsolutePath();
        try (var connection = DriverManager.getConnection(url); var ddl = connection.createStatement()) {
            ddl.executeUpdate("CREATE TABLE probe (value INTEGER NOT NULL)");
            try (var insert = connection.prepareStatement("INSERT INTO probe VALUES (?)")) {
                insert.setLong(1, input.longValue());
                insert.executeUpdate();
            }
        }
        try (var connection = DriverManager.getConnection(url);
             var query = connection.createStatement();
             var rows = query.executeQuery("SELECT value FROM probe")) {
            assertEquals(true, rows.next());
            assertEquals(expected.longValue(), rows.getLong(1), scenario.id());
            assertEquals(false, rows.next());
        }
    }
}
