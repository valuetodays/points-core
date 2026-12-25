package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.valuetodays.points.application.AccountService;
import io.github.valuetodays.points.application.AccountLifecycle;
import io.github.valuetodays.points.infrastructure.SqliteGrantStore;
import io.github.valuetodays.points.domain.SourceRef;
import io.github.valuetodays.points.recharge.application.RechargeAuthorization;
import io.github.valuetodays.points.domain.OwnerRef;
import io.github.valuetodays.points.domain.Quantity;
import io.github.valuetodays.points.recharge.domain.*;
import io.github.valuetodays.points.recharge.application.RechargeService;
import io.github.valuetodays.points.recharge.infrastructure.SqliteRechargeRepository;
import io.github.valuetodays.points.recharge.application.RechargePaymentService;
import io.github.valuetodays.points.recharge.application.RechargePurchaseService;
import io.github.valuetodays.points.domain.AccountAction;
import io.github.valuetodays.points.domain.DomainException;
import java.nio.file.Path;
import java.time.*;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class RechargePersistenceScenarios {
    private static void fields(JsonNode node, String... names) {
        if (node == null || !node.isObject()) {
            throw new IllegalArgumentException("Expected object");
        }
        var actual = new HashSet<String>();
        node.fieldNames().forEachRemaining(actual::add);
        if (!actual.equals(Set.of(names))) {
            throw new IllegalArgumentException("Unexpected fields");
        }
    }
    private static String string(JsonNode node) {
        if (node == null || !node.isTextual()) {
            throw new IllegalArgumentException("Expected string");
        }
        return node.textValue();
    }
    private static long integer(JsonNode node) {
        if (node == null || !node.isIntegralNumber() || !node.canConvertToLong()) {
            throw new IllegalArgumentException("Expected long");
        }
        return node.longValue();
    }

    static void execute(ScenarioRunner.Scenario scenario, Path db) {
        fields(scenario.given(),"steps");
        fields(scenario.then(),"results");
        if (!scenario.given().get("steps").isArray() || !scenario.then().get("results").isArray()) {
            throw new IllegalArgumentException("Expected arrays");
        }
        var actual = new ArrayList<String>();
        var expected = new ArrayList<String>();
        scenario.then().get("results").forEach(n -> expected.add(string(n)));
        var coreDb=db.resolveSibling(db.getFileName()+"-core.db");
        var accounts=new AccountService(new SqliteGrantStore(coreDb),Clock.fixed(Instant.EPOCH,ZoneOffset.UTC));
        accounts.open(new AccountLifecycle.Open("fixture","open-a","a",new OwnerRef("user","u"),0,
                new SourceRef("test","fixture","recharge")));
        var policy=new RechargeAuthorization() {
            @Override public boolean managePackage(String caller,String id) { return "ops".equals(caller); }
            @Override public boolean order(String caller,String id,OwnerRef owner,String account,OrderAction action) {
                return "app".equals(caller);
            }
        };
        for (var step:scenario.given().get("steps")) {
            var now = Instant.EPOCH.plusSeconds(integer(step.get("at")));
            var service = new RechargeService(new SqliteRechargeRepository(db),"CNY",2,
                    Duration.ofMinutes(30),Clock.fixed(now,ZoneOffset.UTC),
                    new AccountService(new SqliteGrantStore(coreDb),Clock.fixed(now,ZoneOffset.UTC)),policy);
            try {
                switch (string(step.get("op"))) {
                    case "package" -> {
                        fields(step,"op","at","key","money","points");
                        var p = service.createPackage("ops",string(step.get("key")),"p",
                                new Money("CNY",integer(step.get("money")),2),new Quantity(integer(step.get("points")),0));
                        actual.add("PACKAGE:" + p.price().units() + ":" + p.points().units());
                    }
                    case "revise" -> {
                        fields(step,"op","at","key","money","points");
                        var p = service.revisePackage("ops",string(step.get("key")),"p",
                                new Money("CNY",integer(step.get("money")),2),new Quantity(integer(step.get("points")),0));
                        actual.add("PACKAGE:" + p.price().units() + ":" + p.points().units());
                    }
                    case "disable" -> {
                        fields(step,"op","at","key");
                        actual.add("ENABLED:" + service.setPackageEnabled("ops",string(step.get("key")),"p",false).enabled());
                    }
                    case "create" -> {
                        fields(step,"op","at","key","order","account");
                        var o = service.createOrder("app",string(step.get("key")),string(step.get("order")),"p",
                                new OwnerRef("user","u"),string(step.get("account")));
                        actual.add(format(o,now));
                    }
                    case "cancel" -> {
                        fields(step,"op","at","order");
                        actual.add(format(service.cancelOrder("app",string(step.get("order"))),now));
                    }
                    case "payment" -> {
                        fields(step,"op","at","source","message","payment","order","currency","money","scale","occurred");
                        var payments=new RechargePaymentService(new SqliteRechargeRepository(db),
                                Clock.fixed(now,ZoneOffset.UTC),"trusted"::equals);
                        var fact=new PaymentFact(string(step.get("payment")),string(step.get("order")),
                                new Money(string(step.get("currency")),integer(step.get("money")),
                                        Math.toIntExact(integer(step.get("scale")))),
                                Instant.EPOCH.plusSeconds(integer(step.get("occurred"))));
                        var receipt=payments.confirm(string(step.get("source")),string(step.get("message")),fact);
                        actual.add(receipt.fact().paymentId()+":"+receipt.outcome()+":"+receipt.first()+":"
                                +receipt.receivedAt().getEpochSecond());
                    }
                    case "purchase", "fulfill", "recover" -> {
                        fields(step,"op","at","payment");
                        var purchases=new RechargePurchaseService(new SqliteRechargeRepository(db),
                                new io.github.valuetodays.points.application.GrantService(
                                        new SqliteGrantStore(coreDb),Clock.fixed(now,ZoneOffset.UTC)));
                        var payment=string(step.get("payment"));
                        var op=string(step.get("op"));
                        if ("purchase".equals(op)) {
                            var work=purchases.purchase(payment);
                            actual.add(work.state()+":"+work.points().units());
                        } else {
                            var result="fulfill".equals(op)?purchases.fulfill(payment):purchases.recover(payment);
                            var batch=result.batches().getFirst();
                            actual.add("GRANT:"+result.accountId()+":"+batch.originalQuantity().units()+":"+batch.nature()
                                    +":"+batch.source().domain()+":"+batch.source().reference()
                                    +":"+(result.windows().getFirst().intent().expiresAt()==null?"PERMANENT":"EXPIRING"));
                        }
                    }
                    case "transition" -> {
                        fields(step,"op","at","action","revision");
                        var action=AccountAction.valueOf(string(step.get("action")));
                        var revision=integer(step.get("revision"));
                        var coreAccounts=new AccountService(new SqliteGrantStore(coreDb),Clock.fixed(now,ZoneOffset.UTC));
                        var changed=coreAccounts.transition(new AccountLifecycle.Transition("fixture","transition"+revision,
                                "a",action,revision,new SourceRef("test","fixture","recharge"),"scenario"));
                        actual.add(changed.after().name());
                    }
                    case "balance" -> {
                        fields(step,"op","at","account");
                        var core=new io.github.valuetodays.points.application.GrantService(
                                new SqliteGrantStore(coreDb),Clock.fixed(now,ZoneOffset.UTC));
                        actual.add("BALANCE:"+core.balance(string(step.get("account"))).units());
                    }
                    case "read" -> {
                        fields(step,"op","at","order");
                        actual.add(format(service.order("app",string(step.get("order"))),now));
                    }
                    default -> throw new IllegalArgumentException("Unknown operation");
                }
            } catch (RechargeException ex) {
                actual.add(ex.code());
            } catch (DomainException ex) {
                actual.add(ex.code());
            }
        }
        assertEquals(expected,actual,scenario.id());
    }

    private static String format(RechargeOrder order, Instant now) {
        return order.id()+":"+order.price().units()+":"+order.points().units()+":"
                +order.expiresAt().getEpochSecond()+":"+order.statusAt(now).name()+":"
                +(order.cancelledAt()==null?"-":order.cancelledAt().getEpochSecond());
    }
}
