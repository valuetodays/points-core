package io.github.valuetodays.points.marketing.infrastructure;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.valuetodays.points.marketing.domain.*;
import java.util.*;

/** Explicit versioned journal codec; only declared scalar types and closed operators. */
final class CampaignRuleJson {
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    record Rule(EventSchema schema, Condition condition) {}

    private CampaignRuleJson() {}

    static String encode(CampaignConfig config) {
        if (config == null || config.ruleSchema() == null && config.condition() == null) {
            return null;
        }
        var root=MAPPER.createObjectNode();
        root.put("version",1);
        root.set("schema",config.ruleSchema()==null ? MAPPER.nullNode() : schemaNode(config.ruleSchema()));
        root.set("condition",config.condition()==null ? MAPPER.nullNode() : conditionNode(config.condition(),1,new int[1]));
        return root.toString();
    }

    static Rule decode(String json) {
        if (json==null) {
            return new Rule(null,null);
        }
        try {
            var root=MAPPER.readTree(json);
            fields(root,"version","schema","condition");
            if (!root.get("version").isIntegralNumber() || !root.get("version").canConvertToInt()
                    || root.get("version").intValue()!=1) {
                throw new IllegalArgumentException("Unsupported journal rule version");
            }
            var schema=root.get("schema");
            var condition=root.get("condition");
            if (schema.isNull() && condition.isNull()) {
                throw new IllegalArgumentException("Empty journal rule");
            }
            return new Rule(schema.isNull()?null:readSchema(schema),condition.isNull()?null:readCondition(condition,1,new int[1]));
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid campaign rule journal",ex);
        }
    }

    private static ObjectNode schemaNode(EventSchema schema) {
        var node=MAPPER.createObjectNode();
        node.put("eventType",schema.eventType());
        node.put("version",schema.version());
        node.put("factDomain",schema.factDomain());
        var fields=node.putObject("fields");
        for (var entry:new TreeMap<>(schema.fields()).entrySet()) {
            var f=fields.putObject(entry.getKey());
            f.put("kind",entry.getValue().kind()==null?null:entry.getValue().kind().name());
            f.put("required",entry.getValue().required());
        }
        return node;
    }

    private static EventSchema readSchema(JsonNode node) {
        fields(node,"eventType","version","factDomain","fields");
        var v=node.get("version");
        var f=node.get("fields");
        if (!v.isIntegralNumber() || !v.canConvertToInt() || !f.isObject()) {
            throw new IllegalArgumentException("Invalid schema snapshot");
        }
        var map=new HashMap<String,EventSchema.Field>();
        f.fields().forEachRemaining(entry->{
            var value=entry.getValue();
            fields(value,"kind","required");
            if (!value.get("required").isBoolean()) {
                throw new IllegalArgumentException("Invalid required flag");
            }
            String kind=nullableText(value.get("kind"));
            map.put(entry.getKey(),new EventSchema.Field(kind==null?null:EventSchema.Kind.valueOf(kind),value.get("required").booleanValue()));
        });
        return new EventSchema(nullableText(node.get("eventType")),v.intValue(),nullableText(node.get("factDomain")),map);
    }

    private static JsonNode conditionNode(Condition condition,int depth,int[] count) {
        if (depth>16 || ++count[0]>128) {
            throw new CampaignException("CONDITION_LIMIT_EXCEEDED");
        }
        var node=MAPPER.createObjectNode();
        switch (condition) {
            case Condition.Group group -> {
                node.put("kind","GROUP");
                node.put("op",group.junction()==null?null:group.junction().name());
                var children=node.putArray("children");
                for (var child:group.children()) {
                    children.add(conditionNode(child,depth+1,count));
                }
            }
            case Condition.Comparison comparison -> {
                node.put("kind","COMPARISON");
                node.put("op",comparison.operator()==null?null:comparison.operator().name());
                node.put("attribute",comparison.attribute());
                if (comparison.operands().size()>128) {
                    throw new CampaignException("CONDITION_LIMIT_EXCEEDED");
                }
                var values=node.putArray("operands");
                for (var operand:comparison.operands()) {
                    switch (operand) {
                        case Long number -> values.add(number.longValue());
                        case String text -> values.add(text);
                        case Boolean flag -> values.add(flag.booleanValue());
                        default -> throw new CampaignException("INVALID_CONDITION_OPERAND");
                    }
                }
            }
        }
        return node;
    }

    private static Condition readCondition(JsonNode node,int depth,int[] count) {
        if (depth>16 || ++count[0]>128 || !node.isObject()) {
            throw new IllegalArgumentException("Invalid condition size or shape");
        }
        String kind=text(node.required("kind"));
        String op=nullableText(node.required("op"));
        return switch (kind) {
            case "GROUP" -> {
                fields(node,"kind","op","children");
                var children=new ArrayList<Condition>();
                for (var child:array(node.get("children"))) {
                    children.add(readCondition(child,depth+1,count));
                }
                yield new Condition.Group(op==null?null:Condition.Junction.valueOf(op),children);
            }
            case "COMPARISON" -> {
                fields(node,"kind","op","attribute","operands");
                var values=new ArrayList<Object>();
                var operands=array(node.get("operands"));
                if (operands.size()>128) {
                    throw new IllegalArgumentException("Too many operands");
                }
                for (var value:operands) {
                    if (value.isIntegralNumber() && value.canConvertToLong()) {
                        values.add(value.longValue());
                    } else if (value.isTextual()) {
                        values.add(value.textValue());
                    } else if (value.isBoolean()) {
                        values.add(value.booleanValue());
                    } else {
                        throw new IllegalArgumentException("Invalid operand");
                    }
                }
                yield new Condition.Comparison(nullableText(node.get("attribute")),
                        op==null?null:Condition.Operator.valueOf(op),values);
            }
            default -> throw new IllegalArgumentException("Unknown condition kind");
        };
    }
    private static String nullableText(JsonNode node) {
        return node.isNull()?null:text(node);
    }
    private static String text(JsonNode node) {
        if (!node.isTextual()) {
            throw new IllegalArgumentException("Expected text");
        }
        return node.textValue();
    }
    private static JsonNode array(JsonNode node) {
        if (!node.isArray()) {
            throw new IllegalArgumentException("Expected array");
        }
        return node;
    }
    private static void fields(JsonNode node,String... names) {
        var actual=new HashSet<String>();
        node.fieldNames().forEachRemaining(actual::add);
        if (!node.isObject() || !actual.equals(Set.of(names))) {
            throw new IllegalArgumentException("Unexpected rule fields");
        }
    }
}
