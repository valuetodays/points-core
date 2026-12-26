package io.github.valuetodays.points.bootstrap;

import io.github.valuetodays.points.referral.application.ReferralRegistrationService;
import io.github.valuetodays.points.referral.infrastructure.SqliteReferralRepository;
import io.github.valuetodays.points.referral.domain.ReferralException;
import java.nio.file.Path;
import java.time.*;
import java.util.ArrayList;
import static io.github.valuetodays.points.bootstrap.ReferralRegistrationScenarios.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class ReferralPersistenceScenarios {
    static void execute(ScenarioRunner.Scenario scenario,Path db) {
        fields(scenario.given(),"steps");
        fields(scenario.then(),"results");
        if (!scenario.given().get("steps").isArray() || !scenario.then().get("results").isArray()) {
            throw new IllegalArgumentException("Expected arrays");
        }
        var actual=new ArrayList<String>();
        for (var step:scenario.given().get("steps")) {
            var op=string(step.get("op"));
            var at=Instant.parse(string(step.get("at")));
            var service=new ReferralRegistrationService(new SqliteReferralRepository(db),
                    Clock.fixed(at,ZoneOffset.UTC),s->s.equals("trusted")||s.equals("other"));
            try {
                var receipt=switch(op) {
                    case "register" -> {
                        fields(step,"op","at","source","message","fact");
                        yield service.confirm(string(step.get("source")),string(step.get("message")),fact(step.get("fact")));
                    }
                    case "resolve","read" -> {
                        fields(step,"op","at","registration");
                        var id=string(step.get("registration"));
                        yield op.equals("resolve")?service.resolve(id):service.registration(id);
                    }
                    default -> throw new IllegalArgumentException("Unknown referral operation: "+op);
                };
                var proof=receipt.inviterRegistration();
                actual.add(receipt.outcome()+":"+receipt.fact().registrationId()+":"+
                        (proof==null?"-":proof.registrationId())+":"+receipt.receivedAt().getEpochSecond());
            } catch(ReferralException ex) {
                actual.add(ex.code());
            }
        }
        var expected=new ArrayList<String>();
        scenario.then().get("results").forEach(n->expected.add(string(n)));
        assertEquals(expected,actual,scenario.id());
    }
}
