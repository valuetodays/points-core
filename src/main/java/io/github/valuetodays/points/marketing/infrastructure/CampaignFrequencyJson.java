package io.github.valuetodays.points.marketing.infrastructure;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.valuetodays.points.marketing.domain.CampaignConfig;
import io.github.valuetodays.points.marketing.domain.FrequencyPolicy;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Explicit versioned frequency snapshot. SQL NULL represents the legacy empty policy set. */
final class CampaignFrequencyJson {
    private static final ObjectMapper MAPPER=new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private CampaignFrequencyJson() {}

    static String encode(CampaignConfig config) {
        if (config == null || config.frequencyPolicies().isEmpty()) {
            return null;
        }
        var root=MAPPER.createObjectNode();
        root.put("version",1);
        var rows=root.putArray("policies");
        for (var policy:config.frequencyPolicies()) {
            var row=rows.addObject();
            row.put("period",policy.period().name());
            row.put("maximum",policy.maximum());
            row.put("zone",policy.zoneId());
        }
        return root.toString();
    }

    static List<FrequencyPolicy> decode(String json) {
        if (json == null) {
            return List.of();
        }
        try {
            var root=MAPPER.readTree(json);
            fields(root,Set.of("version","policies"));
            var version=root.get("version");
            var rows=root.get("policies");
            if (!version.isIntegralNumber() || !version.canConvertToInt() || version.intValue()!=1
                    || !rows.isArray() || rows.isEmpty()) {
                throw new IllegalArgumentException("Invalid frequency journal envelope");
            }
            var result=new ArrayList<FrequencyPolicy>();
            for (var row:rows) {
                fields(row,Set.of("period","maximum","zone"));
                var maximum=row.get("maximum");
                if (!maximum.isIntegralNumber() || !maximum.canConvertToLong()) {
                    throw new IllegalArgumentException("Invalid maximum");
                }
                result.add(new FrequencyPolicy(FrequencyPolicy.Period.valueOf(text(row.get("period"))),
                        maximum.longValue(),text(row.get("zone"))));
            }
            return List.copyOf(result);
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid campaign frequency journal",ex);
        }
    }

    private static String text(JsonNode node) {
        if (!node.isTextual()) {
            throw new IllegalArgumentException("Expected text");
        }
        return node.textValue();
    }

    private static void fields(JsonNode node,Set<String> expected) {
        var actual=new HashSet<String>();
        node.fieldNames().forEachRemaining(actual::add);
        if (!node.isObject() || !actual.equals(expected)) {
            throw new IllegalArgumentException("Unexpected frequency fields");
        }
    }
}
