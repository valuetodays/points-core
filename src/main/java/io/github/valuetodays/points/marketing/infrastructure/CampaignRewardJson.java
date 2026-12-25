package io.github.valuetodays.points.marketing.infrastructure;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.valuetodays.points.marketing.domain.*;
import io.github.valuetodays.points.domain.SourceRef;
import io.github.valuetodays.points.domain.UsageScope;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

/** Explicit reward snapshot; NULL is the original fixed-reward representation. */
final class CampaignRewardJson {
    private static final ObjectMapper MAPPER=new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    record Reward(RewardPolicy.Proportional policy,PaymentFactBinding binding,RewardSettings settings) {}
    private CampaignRewardJson() {}

    static String encode(CampaignConfig config) {
        if (config==null || config.proportionalReward()==null && config.paymentBinding()==null && config.rewardSettings()==null) {
            return null;
        }
        var root=MAPPER.createObjectNode();
        root.put("version",config.rewardSettings()==null?1:2);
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
        var settings=config.rewardSettings();
        if (settings!=null) {
            var row=root.putObject("settings");
            row.put("nature",settings.nature());
            var source=row.putObject("source");
            source.put("domain",settings.source().domain());
            source.put("type",settings.source().type());
            source.put("reference",settings.source().reference());
            var scope=row.putObject("scope");
            scope.put("unrestricted",settings.scope().unrestricted());
            var purposes=scope.putArray("purposes");
            settings.scope().purposes().stream().sorted().forEach(purposes::add);
            row.put("fixedExpiry",settings.fixedExpiry()==null?null:settings.fixedExpiry().toString());
            row.put("relativeValidity",settings.relativeValidity()==null?null:settings.relativeValidity().toString());
            row.put("exclusiveGroup",settings.exclusiveGroup());
            row.put("priority",settings.priority());
        }
        return root.toString();
    }

    static Reward decode(String json) {
        if (json==null) {
            return new Reward(null,null,null);
        }
        try {
            var root=MAPPER.readTree(json);
            long version=integer(root.get("version"));
            if (version==1) {
                fields(root,"version","policy","binding");
            } else if (version==2) {
                fields(root,"version","policy","binding","settings");
            } else {
                throw new IllegalArgumentException("Unknown reward snapshot version");
            }
            var policy=root.get("policy");
            var binding=root.get("binding");
            if (version==1 && policy.isNull() && binding.isNull()) {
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
            return new Reward(p,b,version==2?readSettings(root.get("settings")):null);
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid campaign reward journal",ex);
        }
    }

    private static RewardSettings readSettings(JsonNode row) {
        fields(row,"nature","source","scope","fixedExpiry","relativeValidity","exclusiveGroup","priority");
        var source=row.get("source");
        fields(source,"domain","type","reference");
        var scope=row.get("scope");
        fields(scope,"unrestricted","purposes");
        if (!scope.get("unrestricted").isBoolean() || !scope.get("purposes").isArray()) {
            throw new IllegalArgumentException("Invalid reward scope");
        }
        var purposes=new HashSet<String>();
        for (var purpose:scope.get("purposes")) {
            if (!purposes.add(text(purpose))) {
                throw new IllegalArgumentException("Duplicate reward purpose");
            }
        }
        var fixed=row.get("fixedExpiry");
        var relative=row.get("relativeValidity");
        var group=row.get("exclusiveGroup");
        return new RewardSettings(text(row.get("nature")),
                new SourceRef(text(source.get("domain")),text(source.get("type")),text(source.get("reference"))),
                new UsageScope(scope.get("unrestricted").booleanValue(),purposes),
                fixed.isNull()?null:Instant.parse(text(fixed)),
                relative.isNull()?null:Duration.parse(text(relative)),
                group.isNull()?null:text(group),Math.toIntExact(integer(row.get("priority"))));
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
