package io.github.valuetodays.points.bootstrap;

import io.github.valuetodays.points.application.*;
import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.infrastructure.SqliteGrantStore;
import io.github.valuetodays.points.marketing.application.*;
import io.github.valuetodays.points.marketing.domain.*;
import io.github.valuetodays.points.marketing.infrastructure.SqliteRewardRepository;
import io.github.valuetodays.points.marketing.infrastructure.SqliteCampaignRepository;
import java.util.Set;
import java.util.List;
import io.github.valuetodays.points.recharge.application.*;
import io.github.valuetodays.points.recharge.domain.*;
import io.github.valuetodays.points.recharge.infrastructure.SqliteRechargeRepository;
import io.github.valuetodays.points.referral.application.*;
import io.github.valuetodays.points.referral.domain.*;
import io.github.valuetodays.points.referral.infrastructure.SqliteReferralRepository;
import java.nio.file.Path;
import java.time.*;
import java.util.ArrayList;
import static io.github.valuetodays.points.bootstrap.ReferralRegistrationScenarios.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class ReferralFirstRechargeScenarios {
    private static final Money PRICE=new Money("CNY",10000,2);
    static void execute(ScenarioRunner.Scenario scenario,Path db) {
        fields(scenario.given(),"steps");
        fields(scenario.then(),"results");
        if (!scenario.given().get("steps").isArray() || !scenario.then().get("results").isArray()) {
            throw new IllegalArgumentException("Expected arrays");
        }
        var actual=new ArrayList<String>();
        for(var step:scenario.given().get("steps")) {
            var op=string(step.get("op"));
            var at=Instant.parse(string(step.get("at")));
            var clock=Clock.fixed(at,ZoneOffset.UTC);
            var ref=new SqliteReferralRepository(db);
            var rch=new SqliteRechargeRepository(db.resolveSibling(db.getFileName()+".rch"));
            var core=new SqliteGrantStore(db.resolveSibling(db.getFileName()+".core"));
            var accounts=new AccountService(core,clock);
            var marketingDb=db.resolveSibling(db.getFileName()+".mkt");
            var orders=new RechargeService(rch,"CNY",2,Duration.ofMinutes(30),clock,accounts,
                    new RechargeAuthorization(){
                        public boolean managePackage(String caller,String id){return "ops".equals(caller);}
                        public boolean order(String caller,String id,OwnerRef owner,String account,OrderAction action){return "app".equals(caller);}
                    });
            var registrations=new ReferralRegistrationService(ref,clock,"trusted"::equals);
            var qualification=new FirstRechargeQualificationService(ref,rch);
            try {
                String value=switch(op) {
                    case "raceCrossClaims" -> {
                        fields(step,"op","at","payment");
                        yield CrossRefundScenarios.race(ref,rch,db.resolveSibling(db.getFileName()+".rch"),
                                marketingDb,core,clock,string(step.get("payment")),PRICE);
                    }
                    case "faultCrossReversal" -> {
                        fields(step,"op","at","payment","target");
                        yield CrossRefundScenarios.fault(rch,db.resolveSibling(db.getFileName()+".rch"),
                                marketingDb,new GrantService(core,clock),clock,string(step.get("payment")),string(step.get("target")));
                    }
                    case "auditRefundPair" -> {
                        fields(step,"op","at","payment");
                        yield CrossRefundScenarios.auditPair(ref,rch,new SqliteRewardRepository(marketingDb,clock),
                                new GrantService(core,clock),string(step.get("payment")));
                    }
                    case "rechargeCampaign" -> {
                        fields(step,"op","at");
                        var schema=RechargeMarketingBridge.SCHEMA;
                        var admin=new PersistentCampaignAdministration(new SqliteCampaignRepository(marketingDb),
                                (source,id,action)->"ops".equals(source),clock,Set.of(schema.eventType()),
                                List.of(schema),List.of(RechargeMarketingBridge.BINDING));
                        var settings=new RewardSettings("gift",new SourceRef("marketing","campaign","gift"),UsageScope.ANY,
                                null,Duration.ofDays(10),null,0);
                        var config=new CampaignConfig(schema.eventType(),200L,0,Instant.EPOCH,Instant.ofEpochSecond(1000),
                                null,null,List.of(),null,null,settings,400L);
                        admin.createDraft("gift",config,"ops","draft");
                        admin.publish("gift",1,"ops","publish");
                        yield "PUBLISHED:gift";
                    }
                    case "receiveRechargeGift" -> {
                        fields(step,"op","at","payment");
                        var id=string(step.get("payment"));
                        var intake=new PersistentRewardIntake(new BusinessEventValidator(
                                RechargeMarketingBridge.authorization(rch),clock,List.of(RechargeMarketingBridge.SCHEMA)),
                                new SqliteRewardRepository(marketingDb,clock));
                        var result=new RechargeMarketingBridge(rch,intake).receive(id);
                        var event=result.qualification().receipt().event();
                        assertEquals(new BusinessEvent.FactIdentity("payments",id),event.fact());
                        yield "GIFT_RECEIVED|"+event.fact().factId()+"|"+event.accountId()+"|"+result.selections().size();
                    }
                    case "fulfillRechargeGift" -> {
                        fields(step,"op","at","payment");
                        var fact=new BusinessEvent.FactIdentity("payments",string(step.get("payment")));
                        var receipt=new PersistentRewardFulfillment(new SqliteRewardRepository(marketingDb,clock),
                                new GrantService(core,clock)).fulfill(fact,"gift");
                        var q=receipt.batches().getFirst().originalQuantity();
                        assertEquals(1,receipt.batches().size());
                        yield "GRANTED|"+receipt.accountId()+"|"+q.units()+"|"+q.scale()+"|"+
                                receipt.windows().getFirst().intent().expiresAt();
                    }
                    case "reverseRechargeGift" -> {
                        fields(step,"op","at","payment");
                        var results=new RechargeMarketingReversal(rch,new SqliteRewardRepository(marketingDb,clock),
                                new GrantService(core,clock),clock).reverse("r-"+string(step.get("payment")));
                        yield String.join(",",results.stream().map(result->result.campaignId()+"|"+result.state()+"|"+
                                (result.responsibility()==null?"-":result.responsibility().remaining().units())).toList());
                    }
                    case "auditRechargePayment" -> {
                        fields(step,"op","at","payment");
                        var report=new RechargeRefundAudit(rch,new SqliteRewardRepository(marketingDb,clock),
                                new GrantService(core,clock)).audit(string(step.get("payment")));
                        assertEquals(1,report.marketing().size());
                        var gift=report.marketing().getFirst();
                        assertEquals(gift.coreRevoked(),gift.marketingRevoked());
                        yield "RCH_AUDIT|"+report.status()+"|"+report.responsibilitySettled()+"|"+
                                report.purchaseCoreRevoked().units()+"|"+gift.coreRevoked().units();
                    }
                    case "package" -> {
                        fields(step,"op","at");
                        orders.createPackage("ops","p","p",PRICE,new Quantity(1000,0));
                        yield "PACKAGE";
                    }
                    case "order" -> {
                        fields(step,"op","at","order","ownerType","ownerId","account");
                        var owner=new OwnerRef(string(step.get("ownerType")),string(step.get("ownerId")));
                        var account=string(step.get("account"));
                        var id=string(step.get("order"));
                        accounts.open(new AccountLifecycle.Open("fixture","open-"+account,account,owner,0,new SourceRef("test","fixture","recharge")));
                        orders.createOrder("app",id,id,"p",owner,account);
                        yield "ORDER:"+id;
                    }
                    case "pay" -> {
                        fields(step,"op","at","payment","order","occurred");
                        var id=string(step.get("payment"));
                        var payment=new PaymentFact(id,string(step.get("order")),PRICE,Instant.parse(string(step.get("occurred"))));
                        var receipt=new RechargePaymentService(rch,clock,"trusted"::equals).confirm("trusted","m-"+id,payment);
                        yield receipt.outcome()+":"+receipt.first();
                    }
                    case "fulfillPurchase" -> {
                        fields(step,"op","at","payment");
                        var receipt=new RechargePurchaseService(rch,new GrantService(core,clock)).fulfill(string(step.get("payment")));
                        var q=receipt.batches().getFirst().originalQuantity();
                        assertEquals(1,receipt.batches().size());
                        yield "PURCHASE|"+receipt.accountId()+"|"+q.units()+"|"+q.scale();
                    }
                    case "reversePurchase" -> {
                        fields(step,"op","at","payment");
                        var id=string(step.get("payment"));
                        var result=new RechargePurchaseReversal(rch,new GrantService(core,clock)).reverse("r-"+id);
                        assertEquals(id,result.paymentId());
                        yield "PURCHASE_REVERSED|"+result.state();
                    }
                    case "ledgerAudit" -> {
                        fields(step,"op","at","account");
                        var id=string(step.get("account"));
                        var ledger=new LedgerService(core,clock);
                        var audit=ledger.audit(id);
                        var page=ledger.page(new Ledger.Filter(id));
                        if (page.hasMore()) {
                            throw new IllegalArgumentException("Acceptance fixture exceeds single ledger page");
                        }
                        // Independent replay must include exactly the simple fixture's grant/consume/revoke facts.
                        if (page.transactions().stream().anyMatch(t->!Set.of(Ledger.Type.GRANT,Ledger.Type.CONSUME,
                                Ledger.Type.REVOKE).contains(t.ref().type()))) {
                            throw new IllegalArgumentException("Unexpected ledger transaction in acceptance fixture");
                        }
                        var q=ledger.historical(id,at).available();
                        assertEquals(q,new GrantService(core,clock).balance(id));
                        yield "LEDGER|"+audit.status()+"|"+ledgerCount(page,Ledger.Type.GRANT)+"|"+
                                ledgerCount(page,Ledger.Type.CONSUME)+"|"+ledgerCount(page,Ledger.Type.REVOKE)+"|"+q.units()+"|"+q.scale();
                    }
                    case "ledgerHistorical" -> {
                        fields(step,"op","at","account","observedAt");
                        var q=new LedgerService(core,clock).historical(string(step.get("account")),
                                Instant.parse(string(step.get("observedAt")))).available();
                        yield "HISTORY|"+q.units()+"|"+q.scale();
                    }
                    case "refund" -> {
                        fields(step,"op","at","payment","occurred");
                        var id=string(step.get("payment"));
                        var result=new RechargeRefundService(rch,clock,"trusted"::equals,ignored->{})
                            .confirm("trusted","r-"+id,new RefundFact("r-"+id,id,PRICE,Instant.parse(string(step.get("occurred")))));
                        yield result.outcome().name();
                    }
                    case "refundFenced" -> {
                        fields(step,"op","at","payment","occurred");
                        var id=string(step.get("payment"));
                        var result=new RechargeRefundService(rch,clock,"trusted"::equals,
                                new ReferralRefundFence(new SqliteRewardRepository(marketingDb,clock)))
                                .confirm("trusted","r-"+id,new RefundFact("r-"+id,id,PRICE,Instant.parse(string(step.get("occurred")))));
                        yield result.outcome().name();
                    }
                    case "resumeRefundFence" -> {
                        fields(step,"op","at","payment");
                        var id=string(step.get("payment"));
                        yield new RechargeRefundService(rch,clock,"trusted"::equals,
                                new ReferralRefundFence(new SqliteRewardRepository(marketingDb,clock)))
                                .resumeFence("r-"+id).outcome().name();
                    }
                    case "consumeReward" -> {
                        fields(step,"op","at","account","units","scale");
                        var account=string(step.get("account"));
                        var q=new Quantity(integer(step.get("units")),Math.toIntExact(integer(step.get("scale"))));
                        new GrantService(core,clock).consume(new ConsumptionRequest("fixture","consume-"+account,account,q,
                                "test",new SourceRef("test","scenario",account)));
                        yield "CONSUMED|"+q.units()+"|"+q.scale();
                    }
                    case "reverseReferralReward" -> {
                        fields(step,"op","at","payment","role");
                        var role=RegistrationQualification.Role.valueOf(string(step.get("role")));
                        var results=new ReferralRefundReversal(rch,new SqliteRewardRepository(marketingDb,clock),
                                new GrantService(core,clock),clock).reverse("r-"+string(step.get("payment")),role);
                        yield results.isEmpty()?"NO_SELECTION":String.join(",",results.stream().map(result->
                                result.campaignId()+"|"+result.state()+"|"+
                                (result.responsibility()==null?"-":result.responsibility().remaining().units())).toList());
                    }
                    case "refundFenceState" -> {
                        fields(step,"op","at","payment");
                        var id=string(step.get("payment"));
                        var fence=new ReferralRefundFence(new SqliteRewardRepository(marketingDb,clock));
                        var refund=new RechargeRefundService(rch,clock,"trusted"::equals,fence).refund("r-"+id);
                        var acknowledged=rch.read(tx->tx.refundFenceAcknowledged("r-"+id));
                        var status=fence.status(id);
                        yield "FENCE|"+refund.outcome()+"|"+acknowledged+"|"+status.payment()+"|"+
                                status.inviter()+"|"+status.invitee();
                    }
                    case "register" -> {
                        fields(step,"op","at","fact");
                        var fact=fact(step.get("fact"));
                        yield registrations.confirm("trusted","m-"+fact.registrationId(),fact).outcome().name();
                    }
                    case "resolve" -> {
                        fields(step,"op","at","registration");
                        yield registrations.resolve(string(step.get("registration"))).outcome().name();
                    }
                    case "openReward" -> {
                        fields(step,"op","at","account","ownerType","ownerId","scale");
                        var id=string(step.get("account"));
                        var scale=step.get("scale");
                        if (!scale.isIntegralNumber() || !scale.canConvertToInt()) {
                            throw new IllegalArgumentException("Expected integer scale");
                        }
                        accounts.open(new AccountLifecycle.Open("fixture","open-"+id,id,
                                new OwnerRef(string(step.get("ownerType")),string(step.get("ownerId"))),
                                scale.intValue(),new SourceRef("test","fixture",id)));
                        yield "OPEN:"+id;
                    }
                    case "qualifyRegistration" -> {
                        fields(step,"op","at","registration");
                        yield new RegistrationQualificationService(ref).qualify(string(step.get("registration"))).isPresent()
                                ?"QUALIFIED_REGISTRATION":"NO_QUALIFICATION";
                    }
                    case "campaign" -> {
                        fields(step,"op","at","id","trigger","role","scale","kind","units","budget","end","min");
                        var id=string(step.get("id"));
                        var trigger=string(step.get("trigger"));
                        var schema=schema(trigger);
                        var role=RegistrationQualification.Role.valueOf(string(step.get("role")));
                        var scale=Math.toIntExact(integer(step.get("scale")));
                        var kind=string(step.get("kind"));
                        var units=integer(step.get("units"));
                        var min=integer(step.get("min"));
                        var proportional=switch(kind) {
                            case "fixed" -> false;
                            case "proportional" -> true;
                            default -> throw new IllegalArgumentException("Unknown reward kind:"+kind);
                        };
                        if (proportional && !trigger.equals("first-recharge") || !proportional && min!=0) {
                            throw new IllegalArgumentException("Invalid campaign fixture");
                        }
                        var config=config(id,schema,role,scale,proportional,units,integer(step.get("budget")),
                                Instant.ofEpochSecond(integer(step.get("end"))),min,List.of());
                        publish(marketingDb,clock,id,config);
                        yield "PUBLISHED:"+id;
                    }
                    case "transitionReward" -> {
                        fields(step,"op","at","account","action","revision");
                        var id=string(step.get("account"));
                        var action=AccountAction.valueOf(string(step.get("action")));
                        var revision=integer(step.get("revision"));
                        var receipt=accounts.transition(new AccountLifecycle.Transition("fixture","transition-"+id+"-"+revision,
                                id,action,revision,new SourceRef("test","fixture",id),"scenario"));
                        yield "ACCOUNT:"+receipt.after()+":"+receipt.revision();
                    }
                    case "auditReferralPayment","auditReferralRegistration" -> {
                        var payment=op.equals("auditReferralPayment");
                        var key=payment?"payment":"registration";
                        fields(step,"op","at",key);
                        var service=new ReferralRewardAudit(ref,rch,new SqliteRewardRepository(marketingDb,clock),new GrantService(core,clock));
                        var id=string(step.get(key));
                        if (payment) {
                            var report=service.payment(id);
                            yield "AUDIT|"+report.status()+"|"+report.refundResponsibilitySettled()+"|"+auditRoles(report.roles());
                        }
                        var report=service.registration(id);
                        yield "AUDIT|"+report.status()+"|"+auditRoles(report.roles());
                    }
                    case "rewardStatus" -> {
                        fields(step,"op","at","trigger","role","id","campaign");
                        var schema=schema(string(step.get("trigger")));
                        var role=RegistrationQualification.Role.valueOf(string(step.get("role")));
                        var fact=new BusinessEvent.FactIdentity(schema.factDomain(),role.name()+":"+string(step.get("id")));
                        var snapshot=new SqliteRewardRepository(marketingDb,clock).auditSnapshot(fact,string(step.get("campaign")));
                        if (snapshot.selection()==null) {
                            yield "NO_SELECTION";
                        }
                        var request=PersistentRewardFulfillment.requestFor(snapshot.selection().plan());
                        var observed=new GrantService(core,clock).findGrant(request.caller(),request.requestId());
                        if (observed.isPresent()) {
                            assertEquals(request,observed.orElseThrow().request());
                        }
                        if (snapshot.completion()!=null) {
                            var grant=observed.orElseThrow();
                            assertEquals(grant.id(),snapshot.completion().grantId());
                            assertEquals(grant.batches().getFirst().id(),snapshot.completion().batchId());
                        }
                        yield "STATE|"+snapshot.selection().state()+"|"+(snapshot.completion()==null?"NO_LINK":"LINKED")+"|"+
                                (observed.isPresent()?"CORE_OBSERVED":"CORE_NOT_OBSERVED");
                    }
                    case "fulfillReward","recoverReward" -> {
                        fields(step,"op","at","trigger","role","id","campaign");
                        var schema=schema(string(step.get("trigger")));
                        var role=RegistrationQualification.Role.valueOf(string(step.get("role")));
                        var fact=new BusinessEvent.FactIdentity(schema.factDomain(),role.name()+":"+string(step.get("id")));
                        var service=new PersistentRewardFulfillment(new SqliteRewardRepository(marketingDb,clock),
                                new GrantService(core,clock));
                        var campaign=string(step.get("campaign"));
                        var receipt=op.equals("fulfillReward")?service.fulfill(fact,campaign):service.recover(fact,campaign);
                        var q=receipt.batches().getFirst().originalQuantity();
                        yield "GRANTED|"+receipt.accountId()+"|"+q.units()+"|"+q.scale()+"|"+
                                receipt.windows().getFirst().intent().expiresAt();
                    }
                    case "rewardBalance" -> {
                        fields(step,"op","at","account");
                        var id=string(step.get("account"));
                        var grants=new GrantService(core,clock);
                        var q=grants.balance(id);
                        yield "BALANCE|"+q.units()+"|"+q.scale()+"|"+grants.assets(id).size();
                    }
                    case "receiveRegistration","receiveFirstRecharge" -> {
                        var registration=op.equals("receiveRegistration");
                        var idField=registration?"registration":"payment";
                        fields(step,"op","at",idField,"role");
                        var id=string(step.get(idField));
                        var role=RegistrationQualification.Role.valueOf(string(step.get("role")));
                        var intake=new PersistentRewardIntake(new BusinessEventValidator(
                                ReferralMarketingBridge.authorization(ref,rch,accounts),clock,
                                List.of(ReferralMarketingBridge.REGISTRATION_SCHEMA,ReferralMarketingBridge.FIRST_RECHARGE_SCHEMA)),
                                new SqliteRewardRepository(marketingDb,clock));
                        var bridge=new ReferralMarketingBridge(ref,rch,accounts,intake);
                        yield observe(registration?bridge.receiveRegistration(id,role):bridge.receiveFirstRecharge(id,role));
                    }
                    case "qualify","find" -> {
                        fields(step,"op","at","payment");
                        var id=string(step.get("payment"));
                        var result=op.equals("qualify")?qualification.qualify(id):qualification.find(id).orElse(null);
                        yield observe(result);
                    }
                    default -> throw new IllegalArgumentException("Unknown operation:"+op);
                };
                actual.add(value);
            } catch(ReferralException ex) {
                actual.add(ex.code());
            } catch(RechargeException ex) {
                actual.add(ex.code());
            } catch(EventException ex) {
                actual.add(ex.code());
            } catch(DomainException ex) {
                actual.add(ex.code());
            }
        }
        var expected=new ArrayList<String>();
        scenario.then().get("results").forEach(n->expected.add(string(n)));
        assertEquals(expected,actual,scenario.id());
    }
    private static String ledgerCount(Ledger.Page page,Ledger.Type type) {
        var transactions=page.transactions().stream().filter(t->t.ref().type()==type).toList();
        var total=transactions.stream().map(Ledger.Transaction::effectUnits)
                .reduce(java.math.BigInteger.ZERO,java.math.BigInteger::add);
        return transactions.size()+":"+total;
    }
    private static String auditRoles(List<ReferralRewardAudit.RoleReport> roles) {
        return String.join("|",roles.stream().map(role->role.role()+":"+role.intake()+":"+role.status()+":"+
                String.join(",",role.campaigns().stream().map(c->c.campaignId()+":"+
                        (c.remaining()==null?"-":c.remaining().units())+":"+c.responsibilitySettled()).toList())).toList());
    }
    private static long integer(com.fasterxml.jackson.databind.JsonNode node) {
        if (!node.isIntegralNumber() || !node.canConvertToLong()) {
            throw new IllegalArgumentException("Expected integer");
        }
        return node.longValue();
    }
    private static EventSchema schema(String trigger) {
        return switch(trigger) {
            case "registration" -> ReferralMarketingBridge.REGISTRATION_SCHEMA;
            case "first-recharge" -> ReferralMarketingBridge.FIRST_RECHARGE_SCHEMA;
            default -> throw new IllegalArgumentException("Unknown trigger:"+trigger);
        };
    }
    static PersistentCampaignAdministration admin(Path db,Clock clock) {
        var registration=ReferralMarketingBridge.REGISTRATION_SCHEMA;
        var payment=ReferralMarketingBridge.FIRST_RECHARGE_SCHEMA;
        return new PersistentCampaignAdministration(new SqliteCampaignRepository(db),(s,i,a)->"ops".equals(s),
                clock,Set.of(registration.eventType(),payment.eventType()),List.of(registration,payment),
                List.of(ReferralMarketingBridge.FIRST_RECHARGE_BINDING));
    }
    static CampaignConfig config(String id,EventSchema schema,RegistrationQualification.Role role,int scale,
                                 boolean proportional,long units,long budget,Instant end,long min,List<FrequencyPolicy> frequency) {
        var settings=new RewardSettings("gift",new SourceRef("marketing","campaign",id),UsageScope.ANY,
                null,Duration.ofDays(30),null,0);
        return new CampaignConfig(schema.eventType(),proportional?null:units,scale,Instant.EPOCH,end,schema,
                new Condition.Comparison("role",Condition.Operator.EQ,List.of(role.name())),frequency,
                proportional?new RewardPolicy.Proportional("CNY",2,scale,units,1,min,null):null,
                proportional?ReferralMarketingBridge.FIRST_RECHARGE_BINDING:null,settings,budget);
    }
    static void publish(Path db,Clock clock,String id,CampaignConfig config) {
        var admin=admin(db,clock);
        admin.createDraft(id,config,"ops","draft");
        admin.publish(id,1,"ops","publish");
    }
    private static String observe(RewardIntakeResult result) {
        var e=result.qualification().receipt().event();
        return "RECEIVED|"+e.fact().domain()+"|"+e.fact().factId()+"|"+e.beneficiaryId()+"|"+e.accountId()+"|"+
                e.occurredAt()+"|"+e.attributes().get("role")+"|"+e.attributes().get("pointScale")+"|"+
                e.attributes().getOrDefault("paid","-")+"|"+result.selections().size();
    }
    private static String observe(FirstRechargeQualificationService.Result result) {
        if (result==null) {
            return "NONE";
        }
        if (result.qualification()==null) {
            return result.outcome().name();
        }
        var q=result.qualification();
        return result.outcome()+"|"+q.payment().paymentId()+"|"+q.payment().occurredAt()+"|"+
            q.payment().amount().currency()+"|"+q.payment().amount().units()+"|"+q.payment().amount().scale()+"|"+
            q.inviterFact().factDomain()+"|"+q.inviterFact().factId()+"|"+q.inviterFact().beneficiary().accountId()+"|"+
            q.inviteeFact().factId()+"|"+q.inviteeFact().beneficiary().accountId();
    }
}
