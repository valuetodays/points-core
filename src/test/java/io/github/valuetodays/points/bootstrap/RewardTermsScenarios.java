package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.marketing.application.RewardTerms;
import io.github.valuetodays.points.marketing.domain.*;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class RewardTermsScenarios {
    private RewardTermsScenarios() {}
    static void execute(ScenarioRunner.Scenario scenario) {
        var given=scenario.given();
        fields(given,Set.of("nature","source","purposes","fixedExpiry","relativeDays","occurredAt","receivedAt","units","scale"));
        fields(scenario.then(),Set.of("result"));
        var source=given.required("source");
        fields(source,Set.of("domain","type","reference"));
        var purposes=given.required("purposes");
        var fixed=given.required("fixedExpiry");
        var days=given.required("relativeDays");
        String result;
        try {
            var scope=UsageScope.ANY;
            if (!purposes.isNull()) {
                if (!purposes.isArray()) {
                    throw new IllegalArgumentException("Expected array");
                }
                var values=new ArrayList<String>();
                for (var value:purposes) {
                    values.add(text(value));
                }
                scope=UsageScope.only(values);
            }
            var terms=new RewardTerms(text(given.required("nature")),
                    new SourceRef(text(source.required("domain")),text(source.required("type")),text(source.required("reference"))),
                    scope,fixed.isNull()?null:Instant.parse(text(fixed)),days.isNull()?null:Duration.ofDays(integer(days)));
            long units=integer(given.required("units"));
            var reward=new RewardCalculation(units==0?RewardCalculation.Status.ZERO_REWARD:RewardCalculation.Status.REWARD,units,
                    Math.toIntExact(integer(given.required("scale"))));
            var item=terms.materialize(reward,Instant.parse(text(given.required("occurredAt"))),Instant.parse(text(given.required("receivedAt"))));
            if (item.isEmpty()) {
                result="NO_REWARD";
            } else {
                var i=item.orElseThrow();
                result=i.nature()+"|"+i.source().domain()+":"+i.source().type()+":"+i.source().reference()+"|"+
                        i.quantity().units()+":"+i.quantity().scale()+"|"+
                        (i.validity().requestedStart()==null?"IMMEDIATE":i.validity().requestedStart().toString())+"|"+
                        (i.validity().expiresAt()==null?"PERMANENT":i.validity().expiresAt().toString())+"|"+
                        (i.scope().unrestricted()?"ANY":String.join(",",new TreeSet<>(i.scope().purposes())));
            }
        } catch (CampaignException ex) {
            result=ex.code();
        } catch (EventException ex) {
            result=ex.code();
        }
        assertEquals(text(scenario.then().required("result")),result);
    }
    private static long integer(JsonNode node) {
        if (!node.isIntegralNumber() || !node.canConvertToLong()) {
            throw new IllegalArgumentException("Expected signed integer");
        }
        return node.longValue();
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
            throw new IllegalArgumentException("Unexpected fields");
        }
    }
}
