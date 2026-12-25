package io.github.valuetodays.points.marketing.infrastructure;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.valuetodays.points.marketing.domain.*;
import java.util.HashSet;
import java.util.Set;

/** Explicit reward snapshot; NULL is the original fixed-reward representation. */
final class CampaignRewardJson {
    private static final ObjectMapper MAPPER=new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    record Reward(RewardPolicy.Proportional policy,PaymentFactBinding binding) {}
    private CampaignRewardJson() {}

    static String encode(CampaignConfig config) {
        if (config==null || config.proportionalReward()==null && config.paymentBinding()==null) {
            return null;
        }
        var root=MAPPER.createObjectNode();
        root.put("version",1);
        var policy=config.proportionalReward();
        if (policy==null) {
            root.putNull("policy");
        } else {
            var row=root.putObject("policy");
            row.put("currency",policy.currency());
            row.put("paymentScale",policy.paymentScale());
            row.put("pointsScale",policy.pointsScale());
            row.put("numerator",policy.numerator());
            row.put("denominator",policy.denominator());
            row.put("minimumPaidUnits",policy.minimumPaidUnits());
            if (policy.maximumRewardUnits()==null) {
                row.putNull("maximumRewardUnits");
            } else {
                row.put("maximumRewardUnits",policy.maximumRewardUnits().longValue());
            }
        }
        var binding=config.paymentBinding();
        if (binding==null) {
            root.putNull("binding");
        } else {
            var row=root.putObject("binding");
            row.set("schema",CampaignRuleJson.schemaNode(binding.schema()));
            row.put("unitsAttribute",binding.unitsAttribute());
            row.put("currencyAttribute",binding.currencyAttribute());
            row.put("scaleAttribute",binding.scaleAttribute());
        }
        return root.toString();
    }

    static Reward decode(String json) {
        if (json==null) {
            return new Reward(null,null);
        }
        try {
            var root=MAPPER.readTree(json);
            fields(root,"version","policy","binding");
            if (integer(root.get("version"))!=1) {
                throw new IllegalArgumentException("Unknown reward snapshot version");
            }
            var policy=root.get("policy");
            var binding=root.get("binding");
            if (policy.isNull() && binding.isNull()) {
                throw new IllegalArgumentException("Empty reward snapshot");
            }
            RewardPolicy.Proportional p=null;
            PaymentFactBinding b=null;
            if (!policy.isNull()) {
                fields(policy,"currency","paymentScale","pointsScale","numerator","denominator","minimumPaidUnits","maximumRewardUnits");
                var cap=policy.get("maximumRewardUnits");
                p=new RewardPolicy.Proportional(text(policy.get("currency")),Math.toIntExact(integer(policy.get("paymentScale"))),
                        Math.toIntExact(integer(policy.get("pointsScale"))),integer(policy.get("numerator")),
                        integer(policy.get("denominator")),integer(policy.get("minimumPaidUnits")),cap.isNull()?null:integer(cap));
            }
            if (!binding.isNull()) {
                fields(binding,"schema","unitsAttribute","currencyAttribute","scaleAttribute");
                b=new PaymentFactBinding(CampaignRuleJson.readSchema(binding.get("schema")),text(binding.get("unitsAttribute")),
                        text(binding.get("currencyAttribute")),text(binding.get("scaleAttribute")));
            }
            return new Reward(p,b);
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid campaign reward journal",ex);
        }
    }

    private static long integer(JsonNode node) {
        if (!node.isIntegralNumber() || !node.canConvertToLong()) {
            throw new IllegalArgumentException("Expected signed 64-bit integer");
        }
        return node.longValue();
    }
    private static String text(JsonNode node) {
        if (!node.isTextual()) {
            throw new IllegalArgumentException("Expected text");
        }
        return node.textValue();
    }
    private static void fields(JsonNode node,String... names) {
        var actual=new HashSet<String>();
        node.fieldNames().forEachRemaining(actual::add);
        if (!node.isObject() || !actual.equals(Set.of(names))) {
            throw new IllegalArgumentException("Unexpected reward fields");
        }
    }
}
