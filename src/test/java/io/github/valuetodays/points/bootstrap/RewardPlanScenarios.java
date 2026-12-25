package io.github.valuetodays.points.bootstrap;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.marketing.application.*;
import io.github.valuetodays.points.marketing.domain.*;
import io.github.valuetodays.points.marketing.infrastructure.*;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class RewardPlanScenarios {
    private static final Instant T=Instant.parse("2026-12-25T00:00:00Z");
    private static final EventSchema SCHEMA=new EventSchema("payment.confirmed",1,"payments",Map.of(
            "paid",new EventSchema.Field(EventSchema.Kind.INTEGER,true),
            "currency",new EventSchema.Field(EventSchema.Kind.TEXT,true),
            "scale",new EventSchema.Field(EventSchema.Kind.INTEGER,true),
            "first",new EventSchema.Field(EventSchema.Kind.BOOLEAN,true)));
    private static final PaymentFactBinding BINDING=new PaymentFactBinding(SCHEMA,"paid","currency","scale");

    static void execute(ScenarioRunner.Scenario scenario,Path db) {
        var given=scenario.given();
        fields(given,"paid","first","campaigns","occupied","edit");
        fields(scenario.then(),"result");
        var repo=new SqliteCampaignRepository(db);
        var published=admin(db,T);
        var ids=new ArrayList<String>();
        for (var row:array(given.required("campaigns"))) {
            fields(row,"id","fixed","ratio","minimum","cap","firstOnly","once","group","priority","relativeDays","fixedExpiry");
            var id=text(row.required("id"));
            ids.add(id);
            published.createDraft(id,config(row,id),"ops","draft");
            published.publish(id,1,"ops","publish");
        }
        var clock=Clock.fixed(T.plusSeconds(20),ZoneOffset.UTC);
        var validator=new BusinessEventValidator((source,event)->source.equals("pay"),clock,List.of(SCHEMA));
        var intake=new PersistentQualificationIntake(validator,new SqliteQualificationRepository(db,clock));
        var event=new EventSubmission("message","payments","fact",SCHEMA.eventType(),1,T.plusSeconds(10),"subject",
                "beneficiary","account",Map.of("paid",integer(given.required("paid")),"currency","CNY","scale",2L,"first",bool(given.required("first"))));
        var accepted=intake.receive("pay",event);
        var edit=given.required("edit");
        if (!edit.isNull()) {
            fields(edit,"id","units");
            var id=text(edit.required("id"));
            var old=repo.find(id).orElseThrow().revisions().getFirst().config();
            var edited=new CampaignConfig(old.eventType(),integer(edit.required("units")),old.scale(),old.startsAt(),old.endsAt(),
                    old.ruleSchema(),old.condition(),old.frequencyPolicies(),null,null,old.rewardSettings());
            var later=admin(db,T.plusSeconds(25));
            later.saveDraft(id,edited,2,"ops","edit");
            later.publish(id,3,"ops","publish edit");
        }
        var history=new ArrayList<FrequencyParticipation>();
        for (var row:array(given.required("occupied"))) {
            fields(row,"id","state");
            var id=text(row.required("id"));
            history.add(new FrequencyParticipation(id,"beneficiary",new BusinessEvent.FactIdentity("payments","prior-"+id),
                    T.plusSeconds(1),FrequencyParticipation.State.valueOf(text(row.required("state")))));
        }
        var campaigns=ids.stream().map(id->new SqliteCampaignRepository(db).find(id).orElseThrow()).toList();
        String actual;
        try {
            var plans=new RewardPlanner().plan(accepted,validator.schemaFor(accepted.receipt().event()),campaigns,2,history);
            actual=String.join(",",plans.stream().map(p->p.campaignId()+"@"+p.revision()+":"+p.item().quantity().units()
                    +":"+p.item().quantity().scale()+":"+(p.item().validity().expiresAt()==null?"PERMANENT":p.item().validity().expiresAt())
                    +":"+p.item().source().reference()+":"+String.join("+",new TreeSet<>(p.item().scope().purposes()))).toList());
        } catch (CampaignException ex) {
            actual=ex.code();
        } catch (EventException ex) {
            actual=ex.code();
        }
        assertEquals(text(scenario.then().required("result")),actual);
    }
    private static PersistentCampaignAdministration admin(Path db,Instant at) {
        return new PersistentCampaignAdministration(new SqliteCampaignRepository(db),(actor,id,action)->actor.equals("ops"),
                Clock.fixed(at,ZoneOffset.UTC),Set.of(SCHEMA.eventType()),List.of(SCHEMA),List.of(BINDING));
    }
    private static CampaignConfig config(JsonNode row,String id) {
        var fixed=row.required("fixed");
        var ratio=row.required("ratio");
        var cap=row.required("cap");
        var days=row.required("relativeDays");
        var expiry=row.required("fixedExpiry");
        var group=row.required("group");
        var terms=new RewardSettings("gift",new SourceRef("marketing","campaign",id),UsageScope.only(List.of("video")), 
                expiry.isNull()?null:Instant.parse(text(expiry)),days.isNull()?null:Duration.ofDays(integer(days)),
                group.isNull()?null:text(group),Math.toIntExact(integer(row.required("priority"))));
        var frequency=bool(row.required("once"))?List.of(new FrequencyPolicy(FrequencyPolicy.Period.ONCE,1,"UTC")):List.<FrequencyPolicy>of();
        var condition=bool(row.required("firstOnly"))?new Condition.Comparison("first",Condition.Operator.EQ,List.of(true)):null;
        RewardPolicy.Proportional policy=null;
        if (!ratio.isNull()) {
            policy=new RewardPolicy.Proportional("CNY",2,2,integer(ratio),2,integer(row.required("minimum")),cap.isNull()?null:integer(cap));
        }
        return new CampaignConfig(SCHEMA.eventType(),fixed.isNull()?null:integer(fixed),2,T,T.plusSeconds(120),
                condition==null?null:SCHEMA,condition,frequency,policy,policy==null?null:BINDING,terms);
    }
    private static String text(JsonNode node) {
        if (!node.isTextual()) {
            throw new IllegalArgumentException("Expected text");
        }
        return node.textValue();
    }
    private static long integer(JsonNode node) {
        if (!node.isIntegralNumber() || !node.canConvertToLong()) {
            throw new IllegalArgumentException("Expected signed 64-bit integer");
        }
        return node.longValue();
    }
    private static boolean bool(JsonNode node) {
        if (!node.isBoolean()) {
            throw new IllegalArgumentException("Expected boolean");
        }
        return node.booleanValue();
    }
    private static JsonNode array(JsonNode node) {
        if (!node.isArray()) {
            throw new IllegalArgumentException("Expected array");
        }
        return node;
    }
    private static void fields(JsonNode node,String... names) {
        var keys=new HashSet<String>();
        node.fieldNames().forEachRemaining(keys::add);
        if (!node.isObject() || !keys.equals(Set.of(names))) {
            throw new IllegalArgumentException("Unexpected fields "+keys);
        }
    }
}
