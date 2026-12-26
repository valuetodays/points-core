package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.valuetodays.points.domain.OwnerRef;
import io.github.valuetodays.points.referral.domain.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class ReferralRegistrationScenarios {
    static void execute(ScenarioRunner.Scenario scenario) {
        var given=scenario.given();
        fields(given,"fact","receivedAt","inviterAtAcceptance","resolve");
        fields(scenario.then(),"results");
        if (!given.get("resolve").isArray() || !scenario.then().get("results").isArray()) {
            throw new IllegalArgumentException("Expected arrays");
        }
        var original=fact(given.get("fact"));
        var received=Instant.parse(string(given.get("receivedAt")));
        var receipt=new RegistrationReceipt(original,received,optionalFact(given.get("inviterAtAcceptance")));
        var actual=new ArrayList<String>();
        actual.add(observe(receipt));
        for (var step:given.get("resolve")) {
            try {
                receipt=receipt.resolve(optionalFact(step));
                assertEquals(original,receipt.fact());
                assertEquals(received,receipt.receivedAt());
                actual.add(observe(receipt));
            } catch (ReferralException ex) {
                actual.add(ex.code());
            }
        }
        var expected=new ArrayList<String>();
        scenario.then().get("results").forEach(n->expected.add(string(n)));
        assertEquals(expected,actual,scenario.id());
    }

    private static String observe(RegistrationReceipt receipt) {
        var proof=receipt.inviterRegistration();
        return receipt.outcome()+":"+(proof==null?"-":proof.registrationId())+":"+receipt.receivedAt().getEpochSecond();
    }
    private static RegistrationFact optionalFact(JsonNode node) {
        return node.isNull()?null:fact(node);
    }
    private static RegistrationFact fact(JsonNode node) {
        fields(node,"registrationId","ownerType","ownerId","account","scale","occurredAt","inviterType","inviterId");
        var type=node.get("inviterType");
        var id=node.get("inviterId");
        if (type.isNull()!=id.isNull()) {
            throw new IllegalArgumentException("Incomplete inviter identity");
        }
        var inviter=type.isNull()?null:new OwnerRef(string(type),string(id));
        return new RegistrationFact(string(node.get("registrationId")),
                new OwnerRef(string(node.get("ownerType")),string(node.get("ownerId"))),
                string(node.get("account")),Math.toIntExact(integer(node.get("scale"))),
                Instant.parse(string(node.get("occurredAt"))),inviter);
    }
    private static void fields(JsonNode node,String... names) {
        if (node==null || !node.isObject()) {
            throw new IllegalArgumentException("Expected object");
        }
        var actual=new HashSet<String>();
        node.fieldNames().forEachRemaining(actual::add);
        if (!actual.equals(Set.of(names))) {
            throw new IllegalArgumentException("Unexpected fields: "+actual);
        }
    }
    private static long integer(JsonNode node) {
        if (node==null || !node.isIntegralNumber() || !node.canConvertToLong()) {
            throw new IllegalArgumentException("Expected long");
        }
        return node.longValue();
    }
    private static String string(JsonNode node) {
        if (node==null || !node.isTextual()) {
            throw new IllegalArgumentException("Expected text");
        }
        return node.textValue();
    }
}
