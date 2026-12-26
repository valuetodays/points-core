package io.github.valuetodays.points.bootstrap;

import io.github.valuetodays.points.application.*;
import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.infrastructure.SqliteGrantStore;
import io.github.valuetodays.points.marketing.application.*;
import io.github.valuetodays.points.marketing.domain.*;
import io.github.valuetodays.points.marketing.infrastructure.SqliteRewardRepository;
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
            var orders=new RechargeService(rch,"CNY",2,Duration.ofMinutes(30),clock,accounts,
                    new RechargeAuthorization(){
                        public boolean managePackage(String caller,String id){return "ops".equals(caller);}
                        public boolean order(String caller,String id,OwnerRef owner,String account,OrderAction action){return "app".equals(caller);}
                    });
            var registrations=new ReferralRegistrationService(ref,clock,"trusted"::equals);
            var qualification=new FirstRechargeQualificationService(ref,rch);
            try {
                String value=switch(op) {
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
                    case "refund" -> {
                        fields(step,"op","at","payment","occurred");
                        var id=string(step.get("payment"));
                        var result=new RechargeRefundService(rch,clock,"trusted"::equals,ignored->{})
                            .confirm("trusted","r-"+id,new RefundFact("r-"+id,id,PRICE,Instant.parse(string(step.get("occurred")))));
                        yield result.outcome().name();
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
                    case "receiveRegistration","receiveFirstRecharge" -> {
                        var registration=op.equals("receiveRegistration");
                        var idField=registration?"registration":"payment";
                        fields(step,"op","at",idField,"role");
                        var id=string(step.get(idField));
                        var role=RegistrationQualification.Role.valueOf(string(step.get("role")));
                        var intake=new PersistentRewardIntake(new BusinessEventValidator(
                                ReferralMarketingBridge.authorization(ref,rch,accounts),clock,
                                List.of(ReferralMarketingBridge.REGISTRATION_SCHEMA,ReferralMarketingBridge.FIRST_RECHARGE_SCHEMA)),
                                new SqliteRewardRepository(db.resolveSibling(db.getFileName()+".mkt"),clock));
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
            }
        }
        var expected=new ArrayList<String>();
        scenario.then().get("results").forEach(n->expected.add(string(n)));
        assertEquals(expected,actual,scenario.id());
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
