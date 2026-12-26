package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.valuetodays.points.domain.AccountAction;
import io.github.valuetodays.points.domain.DomainException;
import io.github.valuetodays.points.marketing.domain.EventException;
import io.github.valuetodays.points.marketing.domain.CampaignException;
import io.github.valuetodays.points.recharge.domain.RechargeException;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class RechargeMarketingScenarios {
    static void execute(ScenarioRunner.Scenario scenario,Path db) {
        fields(scenario.given(),"steps");
        fields(scenario.then(),"results");
        if (!scenario.given().get("steps").isArray() || !scenario.then().get("results").isArray()) {
            throw new IllegalArgumentException("Expected arrays");
        }
        var f=new RechargeMarketingIntegrationTest.Fixture(db);
        f.setup();
        f.order("o1","a",RechargeMarketingIntegrationTest.OWNER);
        var actual=new ArrayList<String>();
        var expected=new ArrayList<String>();
        scenario.then().get("results").forEach(n->expected.add(string(n)));
        for (var step:scenario.given().get("steps")) {
            long at=integer(step.get("at"));
            try {
                switch (string(step.get("op"))) {
                    case "campaign" -> {
                        fields(step,"op","at","firstOnly","budget","end");
                        if (at!=0) {
                            throw new IllegalArgumentException("Fixture campaign publication at Epoch");
                        }
                        f.campaign(bool(step.get("firstOnly")),integer(step.get("budget")),integer(step.get("end")));
                        actual.add("PUBLISHED");
                    }
                    case "payment" -> {
                        fields(step,"op","at","message","payment","occurred");
                        var receipt=f.pay(string(step.get("payment")),string(step.get("message")),"o1",
                                integer(step.get("occurred")),at,RechargeMarketingIntegrationTest.PRICE);
                        actual.add(receipt.outcome()+":"+receipt.first());
                    }
                    case "refund" -> {
                        fields(step,"op","at","source","message","refund","payment","currency","money","scale","occurred");
                        var service=new io.github.valuetodays.points.recharge.application.RechargeRefundService(
                                f.recharge(),f.clock(at),"trusted"::equals,
                                new io.github.valuetodays.points.marketing.infrastructure.SqliteRewardRepository(
                                        f.marketingDb,f.clock(at))::fenceFact);
                        var receipt=service.confirm(string(step.get("source")),string(step.get("message")),
                                new io.github.valuetodays.points.recharge.domain.RefundFact(string(step.get("refund")),
                                        string(step.get("payment")),new io.github.valuetodays.points.recharge.domain.Money(
                                        string(step.get("currency")),integer(step.get("money")),Math.toIntExact(integer(step.get("scale")))),
                                        RechargeMarketingIntegrationTest.T.plusSeconds(integer(step.get("occurred")))));
                        actual.add(receipt.outcome()+":"+receipt.receivedAt().getEpochSecond());
                    }
                    case "refundStatus" -> {
                        fields(step,"op","at","refund");
                        var service=new io.github.valuetodays.points.recharge.application.RechargeRefundService(
                                f.recharge(),f.clock(at),"trusted"::equals,
                                new io.github.valuetodays.points.marketing.infrastructure.SqliteRewardRepository(
                                        f.marketingDb,f.clock(at))::fenceFact);
                        var receipt=service.refund(string(step.get("refund")));
                        actual.add(receipt.outcome()+":"+receipt.receivedAt().getEpochSecond());
                    }
                    case "marketing" -> {
                        fields(step,"op","at","payment","allowed");
                        var received=f.marketing(string(step.get("payment")),at,bool(step.get("allowed")));
                        var disposition=received.qualification().disposition();
                        if (received.selections().isEmpty()) {
                            actual.add(disposition+":EMPTY");
                        } else {
                            var selected=received.selections().getFirst();
                            actual.add(disposition+":"+selected.state()+":"+selected.plan().item().quantity().units());
                        }
                    }
                    case "purchase" -> {
                        fields(step,"op","at","payment");
                        var receipt=f.purchases(at).fulfill(string(step.get("payment")));
                        actual.add("PURCHASE:"+receipt.batches().getFirst().originalQuantity().units());
                    }
                    case "gift", "recoverGift" -> {
                        fields(step,"op","at","payment");
                        var receipt=f.gift(string(step.get("payment")),at,"recoverGift".equals(string(step.get("op"))));
                        actual.add("GIFT:"+receipt.batches().getFirst().originalQuantity().units());
                    }
                    case "reversePurchase" -> {
                        fields(step,"op","at","refund");
                        var result=RechargeRevocationIntegrationTest.purchases(f,at).reverse(string(step.get("refund")));
                        actual.add("PURCHASE_REVERSAL:"+result.state()+":"+result.remainingResponsibility().units()
                                +":"+shortage(result.shortfall()));
                    }
                    case "reverseMarketing" -> {
                        fields(step,"op","at","refund");
                        var results=RechargeRevocationIntegrationTest.marketing(f,at).reverse(string(step.get("refund")));
                        actual.add("GIFT_REVERSAL:"+String.join(",",results.stream().map(result->
                                result.campaignId()+":"+result.state()+":"+
                                (result.responsibility()==null?"-":result.responsibility().remaining().units())+":"
                                +shortage(result.revocation()==null?null:result.revocation().shortfall())).toList()));
                    }
                    case "resumeRefundFence" -> {
                        fields(step,"op","at","refund");
                        var service=new io.github.valuetodays.points.recharge.application.RechargeRefundService(
                                f.recharge(),f.clock(at),"trusted"::equals,
                                new io.github.valuetodays.points.marketing.infrastructure.SqliteRewardRepository(
                                        f.marketingDb,f.clock(at))::fenceFact);
                        actual.add("FENCE:"+service.resumeFence(string(step.get("refund"))).outcome());
                    }
                    case "auditRefund" -> {
                        fields(step,"op","at","payment");
                        var audit=new io.github.valuetodays.points.recharge.application.RechargeRefundAudit(f.recharge(),
                                new io.github.valuetodays.points.marketing.infrastructure.SqliteRewardRepository(f.marketingDb,f.clock(at)),f.core(at));
                        var report=audit.audit(string(step.get("payment")));
                        actual.add("AUDIT:"+report.status()+":"+report.responsibilitySettled()+":"
                                +report.fenceAcknowledged()+":"+report.marketingFenced());
                    }
                    case "consume" -> {
                        fields(step,"op","at","units");
                        RechargeRevocationIntegrationTest.consume(f,integer(step.get("units")),at);
                        actual.add("CONSUMED");
                    }
                    case "ledgerAudit" -> {
                        fields(step,"op","at");
                        var ledger=new io.github.valuetodays.points.application.LedgerService(
                                new io.github.valuetodays.points.infrastructure.SqliteGrantStore(f.coreDb),f.clock(at));
                        var audit=ledger.audit("a");
                        var page=ledger.page(new io.github.valuetodays.points.application.Ledger.Filter("a"));
                        if (page.hasMore()) {
                            throw new IllegalArgumentException("Fixture ledger exceeds one page");
                        }
                        var counts=page.transactions().stream().collect(java.util.stream.Collectors.groupingBy(
                                x->x.ref().type(),java.util.stream.Collectors.counting()));
                        actual.add("LEDGER:"+audit.status()+":"+counts.getOrDefault(io.github.valuetodays.points.application.Ledger.Type.GRANT,0L)
                                +":"+counts.getOrDefault(io.github.valuetodays.points.application.Ledger.Type.CONSUME,0L)
                                +":"+counts.getOrDefault(io.github.valuetodays.points.application.Ledger.Type.REVOKE,0L));
                    }
                    case "balance" -> {
                        fields(step,"op","at");
                        actual.add("BALANCE:"+f.core(at).balance("a").units()+":"+f.core(at).assets("a").size());
                    }
                    case "transition" -> {
                        fields(step,"op","at","action","revision");
                        var action=AccountAction.valueOf(string(step.get("action")));
                        f.transition(action,integer(step.get("revision")),at);
                        actual.add(action.name());
                    }
                    default -> throw new IllegalArgumentException("Unknown marketing bridge step");
                }
            } catch (RechargeException ex) {
                actual.add(ex.code());
            } catch (EventException ex) {
                actual.add(ex.code());
            } catch (CampaignException ex) {
                actual.add(ex.code());
            } catch (DomainException ex) {
                actual.add(ex.code());
            }
        }
        assertEquals(expected,actual,scenario.id());
    }

    private static String shortage(io.github.valuetodays.points.application.Correction.Shortfall shortfall) {
        if (shortfall==null) {
            return "-";
        }
        var current=shortfall.current();
        return current.remaining().units()+":"+current.consumed().units()+":"+current.frozen().units()+":"
                +current.expired().units()+":"+current.revoked().units();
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
    private static boolean bool(JsonNode node) {
        if (node==null || !node.isBoolean()) {
            throw new IllegalArgumentException("Expected boolean");
        }
        return node.booleanValue();
    }
}
