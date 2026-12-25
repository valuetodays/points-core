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

/** Three explicit business fixtures; real marketing and core stores, never mock a successful grant. */
final class RewardBusinessScenarios {
    private static final Instant T=Instant.parse("2026-12-25T00:00:00Z");
    private static final EventSchema REGISTRATION=new EventSchema("registration.completed",1,"registration",Map.of());
    private static final EventSchema PAYMENT=new EventSchema("payment.confirmed",1,"payments",Map.of(
            "paid",new EventSchema.Field(EventSchema.Kind.INTEGER,true),
            "currency",new EventSchema.Field(EventSchema.Kind.TEXT,true),
            "scale",new EventSchema.Field(EventSchema.Kind.INTEGER,true),
            "first",new EventSchema.Field(EventSchema.Kind.BOOLEAN,true)));
    private static final EventSchema INVITATION=new EventSchema("invitation.qualified",1,"invitations",Map.of(
            "invitation",new EventSchema.Field(EventSchema.Kind.TEXT,true),
            "role",new EventSchema.Field(EventSchema.Kind.TEXT,true)));
    private static final PaymentFactBinding BINDING=new PaymentFactBinding(PAYMENT,"paid","currency","scale");

    static void execute(ScenarioRunner.Scenario scenario,Path db) {
        var profile=scenario.given().required("profile").textValue();
        var schema=switch (profile) {
            case "registration" -> REGISTRATION;
            case "recharge" -> PAYMENT;
            case "invitation" -> INVITATION;
            default -> throw new IllegalArgumentException("Unknown business profile");
        };
        var coreDb=db.resolveSibling(db.getFileName()+".core");
        var clock=Clock.fixed(T,ZoneOffset.UTC);
        var admin=new PersistentCampaignAdministration(new SqliteCampaignRepository(db),(s,i,a)->s.equals("ops"),clock,
                Set.of(schema.eventType()),List.of(schema),profile.equals("recharge")?List.of(BINDING):List.of());
        var source=new SourceRef("marketing","campaign",profile);
        var settings=new RewardSettings("gift",source,profile.equals("recharge")?UsageScope.only(List.of("video")):UsageScope.ANY,
                null,profile.equals("recharge")?Duration.ofDays(30):null,null,0);
        var config=switch (profile) {
            case "registration" -> new CampaignConfig(schema.eventType(),100L,2,T,T.plusSeconds(3600),null,null,
                    List.of(new FrequencyPolicy(FrequencyPolicy.Period.ONCE,1,"UTC")),null,null,settings,100L);
            case "recharge" -> new CampaignConfig(schema.eventType(),null,2,T,T.plusSeconds(3600),PAYMENT,
                    new Condition.Comparison("first",Condition.Operator.EQ,List.of(true)),List.of(),
                    new RewardPolicy.Proportional("CNY",2,2,3,2,100,250L),BINDING,settings,500L);
            case "invitation" -> new CampaignConfig(schema.eventType(),100L,2,T,T.plusSeconds(3600),null,null,List.of(),
                    null,null,settings,200L);
            default -> throw new IllegalArgumentException("Unknown business profile");
        };
        admin.createDraft(profile,config,"ops","draft");
        admin.publish(profile,1,"ops","publish");
        var actual=new ArrayList<String>();
        var seen=new HashMap<String,GrantReceipt>();
        var frozen=new HashMap<String,RewardPlanner.Plan>();
        long elapsed=0;
        for (var step:scenario.given().required("steps")) {
            var seconds=step.path("at").asLong(elapsed+1);
            if (seconds<elapsed) {
                throw new IllegalArgumentException("Scenario clock cannot move backwards");
            }
            elapsed=seconds;
            var at=T.plusSeconds(elapsed);
            var now=Clock.fixed(at,ZoneOffset.UTC);
            var repo=new SqliteRewardRepository(db,now);
            var core=new GrantService(new SqliteGrantStore(coreDb),now);
            var fact=step.path("fact").asText();
            var account=step.path("account").asText();
            var identity=new BusinessEvent.FactIdentity(schema.factDomain(),fact);
            try {
                switch (step.required("op").textValue()) {
                    case "open" -> {
                        new AccountService(new SqliteGrantStore(coreDb),now).open(new AccountLifecycle.Open("provision","open:"+account,
                                account,new OwnerRef("person",step.required("beneficiary").textValue()),2,new SourceRef("provision","account",account)));
                        actual.add("OPEN");
                    }
                    case "receive" -> {
                        var attrs=switch (profile) {
                            case "recharge" -> Map.<String,Object>of("paid",step.required("paid").longValue(),
                                    "currency",step.required("currency").textValue(),"scale",2L,"first",step.required("first").booleanValue());
                            case "invitation" -> Map.<String,Object>of("invitation",step.required("invitation").textValue(),"role",step.required("role").textValue());
                            default -> Map.<String,Object>of();
                        };
                        var intake=new PersistentRewardIntake(new BusinessEventValidator((s,e)->s.equals(profile),now,List.of(schema)),repo);
                        var accepted=intake.receive(step.path("source").asText(profile),new EventSubmission(step.required("message").textValue(),
                                schema.factDomain(),fact,schema.eventType(),1,T,"subject",step.required("beneficiary").textValue(),account,attrs),2);
                        if (accepted.selections().isEmpty()) {
                            actual.add(accepted.qualification().disposition()+":EMPTY");
                        } else {
                            var selected=accepted.selections().getFirst();
                            var prior=frozen.putIfAbsent(fact,selected.plan());
                            if (prior!=null) {
                                assertEquals(prior,selected.plan());
                            }
                            actual.add(accepted.qualification().disposition()+":"+selected.state()+":"+selected.plan().item().quantity().units());
                        }
                    }
                    case "base" -> {
                        // Independent purchase domain, never minted by marketing.
                        var item=new GrantItem("paid",new SourceRef("purchase","payment",fact),new Quantity(step.required("units").longValue(),2));
                        var grant=core.grant(new GrantRequest("purchase",fact,account,List.of(item)));
                        assertEquals(item,grant.request().items().getFirst());
                        actual.add("BASE:"+grant.batches().getFirst().originalQuantity().units());
                    }
                    case "fulfill", "recover" -> {
                        var service=new PersistentRewardFulfillment(repo,core);
                        var grant=step.required("op").textValue().equals("recover")?service.recover(identity,profile):service.fulfill(identity,profile);
                        var plan=frozen.get(fact);
                        assertNotNull(plan);
                        assertEquals(PersistentRewardFulfillment.requestFor(plan),grant.request());
                        assertEquals(source,grant.batches().getFirst().source());
                        assertEquals("gift",grant.batches().getFirst().nature());
                        assertEquals(1,grant.batches().size());
                        var prior=seen.putIfAbsent(fact,grant);
                        if (prior!=null) {
                            assertEquals(prior,grant);
                        }
                        var expires=grant.windows().getFirst().intent().expiresAt();
                        actual.add("GRANT:"+grant.accountId()+":"+grant.batches().getFirst().originalQuantity().units()+":"+
                                (expires==null?"PERMANENT":expires.toString()));
                    }
                    case "balance" -> actual.add("BALANCE:"+core.balance(account).units()+":"+core.assets(account).size());
                    case "eligible" -> actual.add("ELIGIBLE:"+core.eligibleBalance(account,step.required("purpose").textValue()).eligible().units());
                    case "audit" -> {
                        var ledger=new LedgerService(new SqliteGrantStore(coreDb),now);
                        actual.add("AUDIT:"+ledger.audit(account).status()+":"+ledger.page(new Ledger.Filter(account)).transactions().size());
                    }
                    default -> throw new IllegalArgumentException("Unknown step");
                }
            } catch (EventException ex) {
                actual.add(ex.code());
            } catch (CampaignException ex) {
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
