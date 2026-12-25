package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.valuetodays.points.application.AccountLifecycle;
import io.github.valuetodays.points.application.AccountService;
import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.infrastructure.SqliteGrantStore;
import io.github.valuetodays.points.recharge.application.RechargeAuthorization;
import io.github.valuetodays.points.recharge.application.RechargeService;
import io.github.valuetodays.points.recharge.domain.*;
import io.github.valuetodays.points.recharge.infrastructure.SqliteRechargeRepository;
import java.nio.file.Path;
import java.time.*;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class RechargeAccountScenarios {
    private static void fields(JsonNode node,String... names) {
        if (node==null || !node.isObject()) {
            throw new IllegalArgumentException("Expected object");
        }
        var actual=new HashSet<String>();
        node.fieldNames().forEachRemaining(actual::add);
        if (!actual.equals(Set.of(names))) {
            throw new IllegalArgumentException("Unexpected fields");
        }
    }
    private static String string(JsonNode node) {
        if (node==null || !node.isTextual()) {
            throw new IllegalArgumentException("Expected string");
        }
        return node.textValue();
    }
    private static long number(JsonNode node) {
        if (node==null || !node.isIntegralNumber() || !node.canConvertToLong()) {
            throw new IllegalArgumentException("Expected long");
        }
        return node.longValue();
    }

    static void execute(ScenarioRunner.Scenario scenario,Path db) {
        fields(scenario.given(),"steps");
        fields(scenario.then(),"results");
        if (!scenario.given().get("steps").isArray() || !scenario.then().get("results").isArray()) {
            throw new IllegalArgumentException("Expected arrays");
        }
        var expected=new ArrayList<String>();
        scenario.then().get("results").forEach(n -> expected.add(string(n)));
        var actual=new ArrayList<String>();
        var source=new SourceRef("test","fixture","recharge");
        var owner=new OwnerRef("user","u");
        var coreDb=db.resolveSibling(db.getFileName()+"-core.db");
        var allowed=new boolean[]{true};
        var policy=new RechargeAuthorization() {
            @Override public boolean managePackage(String caller,String packageId) {
                return "ops".equals(caller);
            }
            @Override public boolean order(String caller,String orderId,OwnerRef beneficiary,String accountId,OrderAction action) {
                return allowed[0] && "app".equals(caller) && owner.equals(beneficiary);
            }
        };
        for (var step:scenario.given().get("steps")) {
            var now=Instant.EPOCH.plusSeconds(number(step.get("at")));
            var clock=Clock.fixed(now,ZoneOffset.UTC);
            var accounts=new AccountService(new SqliteGrantStore(coreDb),clock);
            var service=new RechargeService(new SqliteRechargeRepository(db),"CNY",2,
                    Duration.ofMinutes(30),clock,accounts,policy);
            try {
                switch (string(step.get("op"))) {
                    case "package" -> {
                        fields(step,"op","at");
                        service.createPackage("ops","p1","p",new Money("CNY",10000,2),new Quantity(1000,0));
                        actual.add("PACKAGE");
                    }
                    case "open" -> {
                        fields(step,"op","at","account","ownerType","ownerId","scale");
                        var account=string(step.get("account"));
                        accounts.open(new AccountLifecycle.Open("fixture","open-"+account,account,
                                new OwnerRef(string(step.get("ownerType")),string(step.get("ownerId"))),
                                Math.toIntExact(number(step.get("scale"))),source));
                        actual.add("OPEN");
                    }
                    case "transition" -> {
                        fields(step,"op","at","account","action","revision");
                        var account=string(step.get("account"));
                        var action=AccountAction.valueOf(string(step.get("action")));
                        var receipt=accounts.transition(new AccountLifecycle.Transition("fixture",account+"-"+action,account,
                                action,number(step.get("revision")),source,"fixture"));
                        actual.add(receipt.after().name());
                    }
                    case "permission" -> {
                        fields(step,"op","at","allowed");
                        if (!step.get("allowed").isBoolean()) {
                            throw new IllegalArgumentException("Expected boolean");
                        }
                        allowed[0]=step.get("allowed").booleanValue();
                        actual.add("PERMISSION:"+allowed[0]);
                    }
                    case "create" -> {
                        fields(step,"op","at","key","order","account");
                        var o=service.createOrder("app",string(step.get("key")),string(step.get("order")),"p",
                                owner,string(step.get("account")));
                        actual.add(o.id()+":"+o.accountId()+":"+o.points().units()+":"+o.statusAt(now).name()+":"+o.expiresAt().getEpochSecond());
                    }
                    default -> throw new IllegalArgumentException("Unknown operation");
                }
            } catch (RechargeException e) {
                actual.add(e.code());
            }
        }
        assertEquals(expected,actual,scenario.id());
    }
}
