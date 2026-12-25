package io.github.valuetodays.points.bootstrap;

import io.github.valuetodays.points.application.*;
import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.infrastructure.SqliteGrantStore;
import io.github.valuetodays.points.marketing.application.*;
import io.github.valuetodays.points.marketing.domain.*;
import io.github.valuetodays.points.marketing.infrastructure.*;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

final class RewardFulfillmentScenarios {
    static void execute(ScenarioRunner.Scenario scenario,Path db) {
        var at=Instant.EPOCH;
        var clock=Clock.fixed(at,ZoneOffset.UTC);
        var coreDb=db.resolveSibling(db.getFileName()+".core");
        var schema=new EventSchema("registration.completed",1,"registration",Map.of());
        var admin=new PersistentCampaignAdministration(new SqliteCampaignRepository(db),(s,i,a)->true,clock,
                Set.of(schema.eventType()),List.of(schema));
        var expiry=scenario.given().has("expirySeconds")?at.plusSeconds(scenario.given().required("expirySeconds").longValue()):null;
        var settings=new RewardSettings("gift",new SourceRef("marketing","campaign","a"),UsageScope.ANY,expiry,null,null,0);
        var maximum=scenario.given().required("budget");
        admin.createDraft("a",new CampaignConfig(schema.eventType(),100L,0,at,at.plusSeconds(60),null,null,List.of(),
                null,null,settings,maximum.isNull()?null:maximum.longValue()),"ops","draft");
        admin.publish("a",1,"ops","publish");
        var actual=new ArrayList<String>();
        var seen=new HashMap<String,GrantReceipt>();
        for (var step:scenario.given().required("steps")) {
            var stepClock=step.has("atSeconds")?Clock.fixed(at.plusSeconds(step.required("atSeconds").longValue()),ZoneOffset.UTC):clock;
            var repo=new SqliteRewardRepository(db,stepClock);
            var core=new GrantService(new SqliteGrantStore(coreDb),stepClock);
            String fact=step.path("fact").asText();
            String account=step.path("account").asText();
            try {
                switch (step.required("op").textValue()) {
                    case "open" -> {
                        new AccountService(new SqliteGrantStore(coreDb),clock).open(new AccountLifecycle.Open("provision","open:"+account,
                                account,new OwnerRef("person",account),0,new SourceRef("provision","account",account)));
                        actual.add("OPEN");
                    }
                    case "receive" -> {
                        var intake=new PersistentRewardIntake(new BusinessEventValidator((s,e)->true,clock,List.of(schema)),repo);
                        var result=intake.receive("trusted",new EventSubmission(step.required("message").textValue(),"registration",fact,
                                schema.eventType(),1,at,"subject",account,account,Map.of()),0);
                        actual.add(result.qualification().disposition()+":"+result.selections().getFirst().state());
                    }
                    case "claim" -> {
                        repo.begin(new BusinessEvent.FactIdentity("registration",fact),"a");
                        actual.add("CLAIMED");
                    }
                    case "coreCommit" -> {
                        var work=repo.begin(new BusinessEvent.FactIdentity("registration",fact),"a");
                        var grant=core.grant(PersistentRewardFulfillment.requestFor(work.plan()));
                        seen.put(fact,grant);
                        actual.add("CORE_COMMITTED");
                    }
                    case "fulfill", "recover" -> {
                        var service=new PersistentRewardFulfillment(repo,core);
                        var identity=new BusinessEvent.FactIdentity("registration",fact);
                        var grant=step.required("op").textValue().equals("recover")?service.recover(identity,"a"):service.fulfill(identity,"a");
                        var previous=seen.putIfAbsent(fact,grant);
                        if (previous!=null) {
                            assertEquals(previous,grant);
                        }
                        actual.add("GRANT:"+grant.accountId()+":"+grant.batches().getFirst().originalQuantity().units());
                    }
                    case "correct" -> {
                        var correctionSchema=PersistentRewardCorrection.SCHEMA;
                        var correction=new PersistentRewardCorrection(new BusinessEventValidator((s,e)->s.equals("trusted"),stepClock,
                                List.of(correctionSchema)),repo,core);
                        actual.add(correction.receive(step.path("source").asText("trusted"),new EventSubmission(
                                step.required("message").textValue(),correctionSchema.factDomain(),step.required("correction").textValue(),
                                correctionSchema.eventType(),1,at,"subject",account,account,
                                Map.of("originalDomain","registration","originalFact",fact,"campaign","a"))).disposition().name());
                    }
                    case "reconcileCorrection" -> actual.add(new PersistentRewardCorrection(
                            new BusinessEventValidator((s,e)->s.equals("trusted"),stepClock,List.of(PersistentRewardCorrection.SCHEMA)),
                            repo,core).reconcile(new BusinessEvent.FactIdentity("registration",fact),"a").name());
                    case "consume" -> {
                        core.consume(new ConsumptionRequest("usage",step.required("message").textValue(),account,
                                new Quantity(step.required("units").longValue(),0),null,new SourceRef("usage","scenario",fact)));
                        actual.add("CONSUMED");
                    }
                    case "revokeFull" -> {
                        var result=new PersistentRewardCorrection(new BusinessEventValidator((s,e)->s.equals("trusted"),stepClock,
                                List.of(PersistentRewardCorrection.SCHEMA)),repo,core)
                                .revokeFull(new BusinessEvent.FactIdentity("registration",fact),"a");
                        actual.add(result.state()+":"+result.requested().units()
                                +(result.shortfall()==null?"":":"+result.shortfall().current().remaining().units()));
                    }
                    case "authorizePartial" -> {
                        var partial=PersistentRewardCorrection.PARTIAL_SCHEMA;
                        var service=new PersistentRewardCorrection(new BusinessEventValidator((s,e)->s.equals("operator"),stepClock,List.of(partial)),repo,core);
                        actual.add(service.receivePartialAuthorization(step.path("source").asText("operator"),new EventSubmission(
                                step.required("message").textValue(),partial.factDomain(),step.required("authorization").textValue(),partial.eventType(),
                                1,at,"operator-1",account,account,Map.of("originalDomain","registration","originalFact",fact,
                                "campaign","a","units",step.required("units").longValue(),"scale",0L,"reason","approved"))).disposition().name());
                    }
                    case "revokePartial" -> {
                        var partial=PersistentRewardCorrection.PARTIAL_SCHEMA;
                        var receipt=new PersistentRewardCorrection(new BusinessEventValidator((s,e)->s.equals("operator"),stepClock,List.of(partial)),repo,core)
                                .revokePartial(new BusinessEvent.FactIdentity(partial.factDomain(),step.required("authorization").textValue()));
                        actual.add("PARTIAL:"+receipt.effects().getFirst().quantity().units());
                    }
                    case "responsibility" -> {
                        var result=new PersistentRewardCorrection(new BusinessEventValidator((s,e)->false,stepClock,List.of()),repo,core)
                                .responsibility(new BusinessEvent.FactIdentity("registration",fact),"a");
                        actual.add("RESPONSIBILITY:"+result.original().units()+":"+result.revoked().units()+":"+result.remaining().units());
                    }
                    case "audit" -> {
                        var report=new PersistentRewardAudit(repo,core).audit(new BusinessEvent.FactIdentity("registration",fact),"a");
                        actual.add("AUDIT:"+report.status()+":"+report.grantVerified()+":"
                                +(report.marketingRevoked()==null?"-":report.marketingRevoked().units())+":"
                                +(report.coreRevoked()==null?"-":report.coreRevoked().units()));
                    }
                    case "terminate" -> actual.add(new PersistentRewardFulfillment(repo,core).terminateExpired(new BusinessEvent.FactIdentity("registration",fact),"a").name());
                    case "summary" -> {
                        var summary=new PersistentCampaignRewardQuery(repo,(actor,id,action)->actor.equals("ops")).read("a","ops");
                        var counts=summary.counts();
                        actual.add("SUMMARY:"+summary.occupiedUnits()+":"+summary.succeededUnits()+":"+summary.remainingUnits()
                                +":"+counts.get(RewardIntakeResult.State.PENDING)+":"+counts.get(RewardIntakeResult.State.UNKNOWN)
                                +":"+counts.get(RewardIntakeResult.State.SUCCEEDED)+":"+counts.get(RewardIntakeResult.State.FAILED_FINAL)
                                +":"+counts.get(RewardIntakeResult.State.BUDGET_INSUFFICIENT));
                    }
                    case "balance" -> actual.add("BALANCE:"+core.balance(account).units()+":"+core.assets(account).size());
                    default -> throw new IllegalArgumentException("Unknown step");
                }
            } catch (EventException ex) {
                actual.add(ex.code());
            } catch (DomainException ex) {
                actual.add(ex.code());
            }
        }
        var expected=new ArrayList<String>();
        scenario.then().required("results").forEach(row->expected.add(row.textValue()));
        assertEquals(expected,actual);
    }
}
