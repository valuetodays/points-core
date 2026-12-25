package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.valuetodays.points.marketing.domain.*;
import java.util.HashSet;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class RewardScenarios {
    private RewardScenarios() {}

    static void execute(ScenarioRunner.Scenario scenario) {
        var given=scenario.given();
        fields(given,Set.of("policy","paid","accountScale"));
        var policy=given.required("policy");
        var paid=given.required("paid");
        String result;
        try {
            RewardPolicy rule=switch (text(policy.required("kind"))) {
                case "FIXED" -> {
                    fields(policy,Set.of("kind","units","pointsScale"));
                    yield new RewardPolicy.Fixed(integer(policy.required("units")),scale(policy.required("pointsScale")));
                }
                case "PROPORTIONAL" -> {
                    fields(policy,Set.of("kind","currency","paymentScale","pointsScale","numerator","denominator",
                            "minimumPaidUnits","maximumRewardUnits"));
                    var cap=policy.required("maximumRewardUnits");
                    yield new RewardPolicy.Proportional(text(policy.required("currency")),
                            scale(policy.required("paymentScale")),scale(policy.required("pointsScale")),
                            integer(policy.required("numerator")),integer(policy.required("denominator")),
                            integer(policy.required("minimumPaidUnits")),cap.isNull()?null:integer(cap));
                }
                default -> throw new IllegalArgumentException("Unknown reward policy");
            };
            PaidAmount amount=null;
            if (!paid.isNull()) {
                fields(paid,Set.of("currency","scale","units"));
                amount=new PaidAmount(text(paid.required("currency")),scale(paid.required("scale")),integer(paid.required("units")));
            }
            var outcome=new RewardCalculator().calculate(rule,amount,scale(given.required("accountScale")));
            result=outcome.status()+":"+outcome.units()+":"+outcome.scale();
        } catch (CampaignException ex) {
            result=ex.code();
        } catch (EventException ex) {
            result=ex.code();
        }
        fields(scenario.then(),Set.of("result"));
        assertEquals(text(scenario.then().required("result")),result);
    }

    private static long integer(JsonNode node) {
        if (!node.isIntegralNumber() || !node.canConvertToLong()) {
            throw new IllegalArgumentException("Expected signed 64-bit integer");
        }
        return node.longValue();
    }

    private static int scale(JsonNode node) {
        if (!node.isIntegralNumber() || !node.canConvertToInt()) {
            throw new IllegalArgumentException("Expected integer scale");
        }
        return node.intValue();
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
            throw new IllegalArgumentException("Unexpected fields: "+keys);
        }
    }
}
