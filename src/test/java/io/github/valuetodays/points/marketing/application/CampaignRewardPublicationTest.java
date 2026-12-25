package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.*;
import io.github.valuetodays.points.marketing.infrastructure.SqliteCampaignRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CampaignRewardPublicationTest {
    @TempDir Path directory;
    private static final Instant T=Instant.EPOCH;
    private static final String TYPE="payment.confirmed";
    private static final EventSchema SCHEMA=new EventSchema(TYPE,1,"payments",Map.of(
            "paid",new EventSchema.Field(EventSchema.Kind.INTEGER,true),
            "currency",new EventSchema.Field(EventSchema.Kind.TEXT,true),
            "scale",new EventSchema.Field(EventSchema.Kind.INTEGER,true),
            "base",new EventSchema.Field(EventSchema.Kind.INTEGER,true)));
    private static final PaymentFactBinding BINDING=new PaymentFactBinding(SCHEMA,"paid","currency","scale");
    private Path db() { return directory.resolve("marketing.db"); }
    private SqliteCampaignRepository repo() { return new SqliteCampaignRepository(db()); }
    private PersistentCampaignAdministration app(Instant at,PaymentFactBinding... bindings) {
        return new PersistentCampaignAdministration(repo(),(actor,id,action)->true,Clock.fixed(at,ZoneOffset.UTC),
                Set.of(TYPE),List.of(SCHEMA),List.of(bindings));
    }
    private static RewardPolicy.Proportional ratio(long n,String currency,int paymentScale) {
        return new RewardPolicy.Proportional(currency,paymentScale,2,n,2,100L,Long.MAX_VALUE);
    }
    private static CampaignConfig cfg(RewardPolicy.Proportional policy,PaymentFactBinding binding) {
        return new CampaignConfig(TYPE,null,2,T,T.plusSeconds(60),null,null,List.of(),policy,binding);
    }
    private static String campaignError(Runnable action) {
        return assertThrows(CampaignException.class,action::run).code();
    }
    private static String eventError(Runnable action) {
        return assertThrows(EventException.class,action::run).code();
    }
    private static BusinessEvent event(Map<String,Object> attrs) {
        return new BusinessEvent(new BusinessEvent.MessageIdentity("pay","message"),new BusinessEvent.FactIdentity("payments","fact"),
                TYPE,1,T,T,"subject","beneficiary","account",attrs);
    }
    private static Map<String,Object> paid(long amount) {
        return Map.of("paid",amount,"currency","CNY","scale",2L,"base",999_999L);
    }
    @Test void registeredPaymentBindingAndHistoricalRewardPolicyRoundTrip() {
        var a=app(T,BINDING);
        var first=cfg(ratio(5,"CNY",2),BINDING);
        a.createDraft("a",first,"ops","draft");
        assertTrue(a.preview("a",1,"ops").valid());
        a.publish("a",1,"ops","publish");
        var b=app(T.plusSeconds(1),BINDING);
        var second=cfg(ratio(7,"CNY",2),BINDING);
        b.saveDraft("a",second,2,"ops","raise ratio");
        b.publish("a",3,"ops","publish");
        var history=repo().find("a").orElseThrow();
        assertEquals(first,history.revisionAt(T).orElseThrow().config());
        assertEquals(second,history.revisionAt(T.plusSeconds(1)).orElseThrow().config());
        var evaluator=new CampaignRewardEvaluator();
        assertEquals(3085,evaluator.evaluate(history.revisions().getFirst(),event(paid(1234)),SCHEMA,2).units());
        assertEquals(4319,evaluator.evaluate(history.revisions().getLast(),event(paid(1234)),SCHEMA,2).units());
    }
    @Test void generalEventSchemaAloneDoesNotAuthorizePaymentBinding() {
        var a=app(T);
        a.createDraft("a",cfg(ratio(5,"CNY",2),BINDING),"ops","draft");
        assertEquals(List.of("UNKNOWN_PAYMENT_BINDING"),a.preview("a",1,"ops").problems());
        assertEquals("UNKNOWN_PAYMENT_BINDING",campaignError(()->a.publish("a",1,"ops","bad")));
        assertEquals(1,a.read("a","ops").version());
    }
    @Test void operatorCannotSubstitutePurchaseBaseAttributeForPaidAmount() {
        var forged=new PaymentFactBinding(SCHEMA,"base","currency","scale");
        var a=app(T,BINDING);
        a.createDraft("a",cfg(ratio(5,"CNY",2),forged),"ops","draft");
        assertEquals(List.of("PAYMENT_BINDING_MISMATCH"),a.preview("a",1,"ops").problems());
        assertEquals("PAYMENT_BINDING_MISMATCH",campaignError(()->a.publish("a",1,"ops","bad")));
    }
    @Test void validatesBindingTypesRequiredAndDistinct() {
        assertEquals("INVALID_PAYMENT_BINDING",campaignError(()->new PaymentFactBinding(SCHEMA,"currency","paid","scale")));
        assertEquals("INVALID_PAYMENT_BINDING",campaignError(()->new PaymentFactBinding(SCHEMA,"paid","currency","paid")));
        var optional=new EventSchema(TYPE,1,"payments",Map.of("paid",new EventSchema.Field(EventSchema.Kind.INTEGER,false),
                "currency",new EventSchema.Field(EventSchema.Kind.TEXT,true),"scale",new EventSchema.Field(EventSchema.Kind.INTEGER,true)));
        assertEquals("INVALID_PAYMENT_BINDING",campaignError(()->new PaymentFactBinding(optional,"paid","currency","scale")));
    }
    @Test void incompleteOrAmbiguousRewardRejected() {
        var first=ratio(5,"CNY",2);
        for (var bad:List.of(cfg(first,null),cfg(null,BINDING),
                new CampaignConfig(TYPE,100L,2,T,T.plusSeconds(60),null,null,List.of(),first,BINDING),
                new CampaignConfig(TYPE,null,1,T,T.plusSeconds(60),null,null,List.of(),first,BINDING))) {
            var c=new Campaign("a");
            c.saveDraft(bad,0,T);
            assertFalse(c.previewPublication(1,T).valid());
            assertEquals("INVALID_CONFIG",campaignError(()->c.publish(1,T,"ops","bad")));
        }
    }
    @Test void publishedPaymentCurrencyAndUnitCannotChange() {
        for (var next:List.of(ratio(7,"USD",2),ratio(7,"CNY",3))) {
            var c=new Campaign("a");
            c.saveDraft(cfg(ratio(5,"CNY",2),BINDING),0,T);
            c.publish(1,T,"ops","publish");
            c.saveDraft(cfg(next,BINDING),2,T.plusSeconds(1));
            assertFalse(c.previewPublication(3,T.plusSeconds(1)).valid());
            assertEquals("INVALID_CONFIG",campaignError(()->c.publish(3,T.plusSeconds(1),"ops","bad")));
            assertEquals(1,c.revisions().size());
        }
    }
    @Test void fixedRewardCanChangeQuantityButCannotBecomeProportional() {
        var a=app(T,BINDING);
        var first=new CampaignConfig(TYPE,100L,2,T,T.plusSeconds(60));
        var second=new CampaignConfig(TYPE,200L,2,T,T.plusSeconds(60));
        a.createDraft("a",first,"ops","draft");
        a.publish("a",1,"ops","publish");
        var b=app(T.plusSeconds(1),BINDING);
        b.saveDraft("a",second,2,"ops","change quantity");
        assertTrue(b.preview("a",3,"ops").valid());
        b.publish("a",3,"ops","publish");
        b.saveDraft("a",cfg(ratio(5,"CNY",2),BINDING),4,"ops","try switch");
        assertEquals(List.of("REWARD_TYPE_CHANGE"),b.preview("a",5,"ops").problems());
        assertEquals("INVALID_CONFIG",campaignError(()->b.publish("a",5,"ops","reject")));
        var history=repo().find("a").orElseThrow();
        assertEquals(List.of(first,second),history.revisions().stream().map(CampaignRevision::config).toList());
        assertEquals(5,history.version());
    }

    @Test void proportionalRewardCanChangeParametersButCannotBecomeFixed() {
        var a=app(T,BINDING);
        var first=cfg(ratio(5,"CNY",2),BINDING);
        var second=cfg(new RewardPolicy.Proportional("CNY",2,2,7,3,200L,4000L),BINDING);
        a.createDraft("a",first,"ops","draft");
        a.publish("a",1,"ops","publish");
        var b=app(T.plusSeconds(1),BINDING);
        b.saveDraft("a",second,2,"ops","change ratio threshold cap");
        assertTrue(b.preview("a",3,"ops").valid());
        b.publish("a",3,"ops","publish");
        b.saveDraft("a",new CampaignConfig(TYPE,100L,2,T,T.plusSeconds(60)),4,"ops","try switch");
        assertEquals(List.of("REWARD_TYPE_CHANGE"),b.preview("a",5,"ops").problems());
        assertEquals("INVALID_CONFIG",campaignError(()->b.publish("a",5,"ops","reject")));
        var history=repo().find("a").orElseThrow();
        assertEquals(List.of(first,second),history.revisions().stream().map(CampaignRevision::config).toList());
        assertEquals(5,history.version());
    }

    @Test void actualPaymentFactMustHaveExactSchemaAndValues() {
        var c=new Campaign("a");
        c.saveDraft(cfg(ratio(5,"CNY",2),BINDING),0,T);
        var r=c.publish(1,T,"ops","publish");
        var e=new CampaignRewardEvaluator();
        assertEquals("PAYMENT_SCHEMA_MISMATCH",eventError(()->e.evaluate(r,event(paid(1000)),new EventSchema(TYPE,2,"payments",SCHEMA.fields()),2)));
        assertEquals("INVALID_PAID_AMOUNT",eventError(()->e.evaluate(r,event(Map.of("paid","1000","currency","CNY","scale",2L)),SCHEMA,2)));
        assertEquals("INVALID_PAID_AMOUNT",eventError(()->e.evaluate(r,event(Map.of("currency","CNY","scale",2L)),SCHEMA,2)));
        assertEquals("PAYMENT_CURRENCY_MISMATCH",eventError(()->e.evaluate(r,event(Map.of("paid",1000L,"currency","USD","scale",2L,"base",0L)),SCHEMA,2)));
        assertEquals("PAYMENT_SCALE_MISMATCH",eventError(()->e.evaluate(r,event(Map.of("paid",1000L,"currency","CNY","scale",3L,"base",0L)),SCHEMA,2)));
    }
    @Test void authorizedValidatedPaymentUsesOnlyBoundAmount() {
        var a=app(T,BINDING);
        a.createDraft("a",cfg(ratio(5,"CNY",2),BINDING),"ops","draft");
        var revision=a.publish("a",1,"ops","publish");
        var validator=new BusinessEventValidator((source,submission)->source.equals("pay"),Clock.fixed(T,ZoneOffset.UTC),List.of(SCHEMA));
        var submission=new EventSubmission("message","payments","fact",TYPE,1,T,"s","b","a",paid(1234));
        assertEquals("UNTRUSTED_EVENT",eventError(()->validator.validate("untrusted",submission)));
        var verified=validator.validate("pay",submission);
        assertEquals(3085,new CampaignRewardEvaluator().evaluate(revision,verified,validator.schemaFor(verified),2).units());
    }

    @Test void conditionAndRewardCanShareExactSchemaButNotDifferentVersions() {
        var condition=new Condition.Comparison("paid",Condition.Operator.BETWEEN,List.of(100L,10000L));
        var policy=ratio(5,"CNY",2);
        var valid=new CampaignConfig(TYPE,null,2,T,T.plusSeconds(60),SCHEMA,condition,List.of(),policy,BINDING);
        var a=app(T,BINDING);
        a.createDraft("a",valid,"ops","draft");
        a.publish("a",1,"ops","publish");
        assertEquals(valid,repo().find("a").orElseThrow().revisions().getFirst().config());
        var different=new EventSchema(TYPE,2,"payments",SCHEMA.fields());
        var invalid=new CampaignConfig(TYPE,null,2,T,T.plusSeconds(60),different,condition,List.of(),policy,BINDING);
        var c=new Campaign("new");
        c.saveDraft(invalid,0,T);
        assertTrue(c.previewPublication(1,T).problems().contains("PAYMENT_RULE_SCHEMA_MISMATCH"));
    }

    @Test void oldFixedJournalUpgradesWithoutRewriting() throws Exception {
        var a=app(T);
        var old=new CampaignConfig(TYPE,100L,2,T,T.plusSeconds(60));
        a.createDraft("a",old,"ops","legacy");
        a.publish("a",1,"ops","publish");
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db());var s=c.createStatement()) {
            boolean column=false;
            try (var rows=s.executeQuery("PRAGMA table_info(marketing_campaign_operation)")) {
                while (rows.next()) {
                    column |= rows.getString("name").equals("reward_json");
                }
            }
            if (column) {
                s.executeUpdate("ALTER TABLE marketing_campaign_operation DROP COLUMN reward_json");
            }
        }
        var r=repo().find("a").orElseThrow().revisions().getFirst();
        assertEquals(old,r.config());
        assertEquals(new RewardPolicy.Fixed(100,2),r.config().rewardPolicy());
        assertEquals(100,new CampaignRewardEvaluator().evaluate(r,null,null,2).units());
    }
    @Test void corruptedPaymentSnapshotFailsClosed() throws Exception {
        var a=app(T,BINDING);
        a.createDraft("a",cfg(ratio(5,"CNY",2),BINDING),"ops","draft");
        a.publish("a",1,"ops","publish");
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db());var s=c.createStatement()) {
            s.executeUpdate("UPDATE marketing_campaign_operation SET reward_json='{}' WHERE op_version=1");
        }
        assertThrows(IllegalStateException.class,()->repo().find("a"));
    }
    @Test void rewardJournalFailureRollsBackEntireEdit() throws Exception {
        var a=app(T,BINDING);
        var first=cfg(ratio(5,"CNY",2),BINDING);
        a.createDraft("a",first,"ops","draft");
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db());var s=c.createStatement()) {
            s.executeUpdate("CREATE TRIGGER fail_reward BEFORE INSERT ON marketing_campaign_operation WHEN NEW.reward_json IS NOT NULL BEGIN SELECT RAISE(ABORT,'fail'); END");
        }
        assertThrows(IllegalStateException.class,()->a.saveDraft("a",cfg(ratio(7,"CNY",2),BINDING),1,"ops","edit"));
        assertEquals(1,a.read("a","ops").version());
        assertEquals(first,a.read("a","ops").draft().orElseThrow());
    }
}
