package io.github.valuetodays.points.marketing.infrastructure;

import io.github.valuetodays.points.marketing.application.*;
import io.github.valuetodays.points.marketing.domain.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.valuetodays.points.marketing.domain.EventReceiptResult.Disposition.*;
import static io.github.valuetodays.points.marketing.domain.QualificationDecision.Outcome.*;
import static io.github.valuetodays.points.marketing.domain.Condition.Operator.*;
import static io.github.valuetodays.points.marketing.domain.Condition.Junction.*;

class SqliteQualificationRepositoryTest {
    @TempDir Path temp;
    private static final Instant T=Instant.EPOCH;
    private static final String TYPE="payment.confirmed";
    private static final EventSchema V1=new EventSchema(TYPE,1,"payments",Map.of(
            "units",new EventSchema.Field(EventSchema.Kind.INTEGER,true),
            "first",new EventSchema.Field(EventSchema.Kind.BOOLEAN,false)));
    private static final EventSchema V2=new EventSchema(TYPE,2,"payments",V1.fields());
    private static final Condition FIRST=new Condition.Comparison("first",EQ,List.of(true));
    private static final Condition RANGE=new Condition.Comparison("units",BETWEEN,List.of(10L,20L));
    private Path db() { return temp.resolve("marketing.db"); }
    private Clock clock(Instant at) { return Clock.fixed(at,ZoneOffset.UTC); }
    private PersistentCampaignAdministration admin(Instant at) {
        return new PersistentCampaignAdministration(new SqliteCampaignRepository(db()),(s,id,a)->true,
                clock(at),Set.of(TYPE,"other"),List.of(V1,V2));
    }
    private PersistentQualificationIntake intake(Instant at, EventSchema... schemas) {
        return new PersistentQualificationIntake(new BusinessEventValidator((s,e)->!s.equals("untrusted") && e.accountId().equals("account"),
                clock(at),List.of(schemas)),new SqliteQualificationRepository(db(),clock(at)));
    }
    private static CampaignConfig rule(EventSchema schema,Condition c) {
        return new CampaignConfig(TYPE,100L,0,T,T.plusSeconds(60),schema,c);
    }
    private void publish(String id,CampaignConfig config,Instant at) {
        var a=admin(at);
        a.createDraft(id,config,"ops","draft");
        a.publish(id,1,"ops","publish");
    }
    private static EventSubmission event(String message,String fact,Instant occurred,int version,Map<String,Object> attrs) {
        return new EventSubmission(message,"payments",fact,TYPE,version,occurred,"subject","beneficiary","account",attrs);
    }
    private static EventSubmission event(String message,String fact,long units) {
        return event(message,fact,T,1,Map.of("units",units,"first",true));
    }
    private static void error(String code,Runnable r) {
        assertEquals(code,assertThrows(EventException.class,r::run).code());
    }
    private static QualificationDecision decision(QualificationResult r,String id) {
        return r.decisions().stream().filter(d->d.campaignId().equals(id)).findFirst().orElseThrow();
    }

    @Test void freezesAllTimeTypeAndConditionOutcomesWithStableOrder() {
        publish("z",rule(V1,new Condition.Group(AND,List.of(FIRST,RANGE))),T);
        publish("a",rule(V1,new Condition.Comparison("units",EQ,List.of(11L))),T);
        publish("b",new CampaignConfig("other",100L,0,T,T.plusSeconds(60)),T);
        admin(T).createDraft("c",rule(V1,RANGE),"ops","draft");
        var result=intake(T,V1).receive("source",event("m","f",10L));
        assertEquals(RECEIVED,result.disposition());
        assertEquals(List.of("a","b","c","z"),result.decisions().stream().map(QualificationDecision::campaignId).toList());
        assertEquals(List.of(CONDITION_NOT_MATCHED,EVENT_TYPE_MISMATCH,NO_PUBLISHED_REVISION,QUALIFIED),
                result.decisions().stream().map(QualificationDecision::outcome).toList());
        assertEquals(2L,decision(result,"z").campaignVersion());
        assertEquals(1L,decision(result,"z").eventRevision());
        assertNull(decision(result,"c").eventRevision());
        assertEquals(Campaign.Status.DRAFT,decision(result,"c").eventStatus());
        assertThrows(UnsupportedOperationException.class,()->result.decisions().clear());
    }

    @Test void missingOptionalAndExactSchemaMismatchAreFrozenRejects() {
        publish("first",rule(V1,new Condition.Group(OR,List.of(RANGE,FIRST))),T);
        publish("v2",rule(V2,RANGE),T);
        var result=intake(T,V1,V2).receive("source",event("m","f",T,1,Map.of("units",10L)));
        assertEquals(CONDITION_REJECTED,decision(result,"first").outcome());
        assertEquals("MISSING_CONDITION_ATTRIBUTE",decision(result,"first").reason());
        assertEquals("CONDITION_SCHEMA_MISMATCH",decision(result,"v2").reason());
        assertEquals(result.decisions(),intake(T.plusSeconds(1),V1).receive("source",event("m","f",T,1,Map.of("units",10L))).decisions());
    }

    @Test void sameTypeAndVersionButDifferentTrustedSchemaCannotMatch() {
        publish("a",rule(V1,RANGE),T);
        var altered=new EventSchema(TYPE,1,"payments",Map.of("units",new EventSchema.Field(EventSchema.Kind.INTEGER,true)));
        var result=intake(T,altered).receive("source",event("m","f",T,1,Map.of("units",10L)));
        assertEquals(CONDITION_REJECTED,result.decisions().getFirst().outcome());
        assertEquals("CONDITION_SCHEMA_MISMATCH",result.decisions().getFirst().reason());
    }

    @Test void replayPreservesHistoricalDecisionAcrossSameMicrosecondPublicationAndNewCampaign() {
        publish("a",rule(V1,RANGE),T);
        var first=intake(T,V1).receive("source",event("m","f",10L));
        admin(T).saveDraft("a",rule(V1,new Condition.Comparison("units",EQ,List.of(99L))),2,"ops","edit");
        admin(T).publish("a",3,"ops","publish");
        publish("later",rule(V1,RANGE),T);
        var replay=intake(T.plusSeconds(1),V1).receive("source",event("m","f",10L));
        var alias=intake(T.plusSeconds(2),V1).receive("other",event("alias","f",10L));
        assertEquals(MESSAGE_REPLAY,replay.disposition());
        assertEquals(FACT_REPLAY,alias.disposition());
        assertEquals(first.receipt(),alias.receipt());
        assertEquals(first.decisions(),replay.decisions());
        assertEquals(first.decisions(),alias.decisions());
        assertEquals(QUALIFIED,first.decisions().getFirst().outcome());
        var fresh=intake(T.plusSeconds(2),V1).receive("source",event("m2","f2",10L));
        assertEquals(CONDITION_NOT_MATCHED,decision(fresh,"a").outcome());
        assertEquals(2L,decision(fresh,"a").eventRevision());
        assertEquals(QUALIFIED,decision(fresh,"later").outcome());
    }

    @Test void lateNewEventUsesOccurrenceVersionButReceiptMustStillBeActive() {
        publish("a",rule(V1,RANGE),T);
        admin(T.plusSeconds(1)).saveDraft("a",rule(V1,new Condition.Comparison("units",EQ,List.of(99L))),2,"ops","edit");
        admin(T.plusSeconds(1)).publish("a",3,"ops","publish");
        var late=intake(T.plusSeconds(2),V1).receive("source",event("m","f",10L));
        assertEquals(QUALIFIED,decision(late,"a").outcome());
        assertEquals(1L,decision(late,"a").eventRevision());
        assertEquals(4L,decision(late,"a").campaignVersion());
        admin(T.plusSeconds(3)).pause("a",4,"ops","pause");
        var paused=intake(T.plusSeconds(4),V1).receive("source",event("m2","f2",10L));
        assertEquals(RECEIPT_NOT_ACTIVE,decision(paused,"a").outcome());
        admin(T.plusSeconds(5)).resume("a",5,"ops","resume");
        var occurredPaused=intake(T.plusSeconds(6),V1).receive("source",event("m3","f3",T.plusSeconds(4),1,Map.of("units",10L)));
        assertEquals(EVENT_NOT_ACTIVE,decision(occurredPaused,"a").outcome());
        var expired=intake(T.plusSeconds(60),V1).receive("source",event("m4","f4",10L));
        assertEquals(RECEIPT_NOT_ACTIVE,decision(expired,"a").outcome());
        assertEquals(late.decisions(),intake(T.plusSeconds(60),V1).receive("source",event("m","f",10L)).decisions());
    }

    @Test void emptyFirstResultIsFrozenNotBackfilled() {
        var empty=intake(T,V1).receive("source",event("m","f",10L));
        assertTrue(empty.decisions().isEmpty());
        publish("new",rule(V1,RANGE),T);
        var alias=intake(T.plusSeconds(1),V1).receive("source",event("alias","f",10L));
        assertEquals(FACT_REPLAY,alias.disposition());
        assertEquals(List.of(),alias.decisions());
        assertEquals(QUALIFIED,intake(T.plusSeconds(1),V1).receive("source",event("m2","f2",10L)).decisions().getFirst().outcome());
    }

    @Test void legacyReceiptCannotBeRetrospectivelyQualifiedOrConsumeAlias() {
        var legacy=new PersistentEventIntake(new BusinessEventValidator((s,e)->true,clock(T),List.of(V1)),
                new SqliteEventReceiptRepository(db(),clock(T)));
        legacy.receive("source",event("m","f",10L));
        publish("a",rule(V1,RANGE),T);
        var app=intake(T,V1);
        error("QUALIFICATION_NOT_FROZEN",()->app.receive("source",event("m","f",10L)));
        error("QUALIFICATION_NOT_FROZEN",()->app.receive("source",event("alias","f",10L)));
        assertEquals(FACT_REPLAY,legacy.receive("source",event("alias","f",10L)).disposition());
    }

    @Test void conflictsAndAuthorizationRejectBeforeReturningFrozenResult() {
        publish("a",rule(V1,RANGE),T);
        var app=intake(T,V1);
        var first=app.receive("source",event("m","f",10L));
        error("MESSAGE_CONFLICT",()->app.receive("source",event("m","f",11L)));
        error("FACT_CONFLICT",()->app.receive("source",event("alias","f",11L)));
        error("UNTRUSTED_EVENT",()->app.receive("untrusted",event("m","f",10L)));
        error("UNTRUSTED_EVENT",()->app.receive("source",new EventSubmission("m","payments","f",TYPE,1,T,"subject","beneficiary","wrong",Map.of("units",10L,"first",true))));
        error("MISSING_EVENT_ATTRIBUTE",()->app.receive("source",event("m","f",T,1,Map.of())));
        error("FUTURE_EVENT",()->app.receive("source",event("new","new",T.plusSeconds(1),1,Map.of("units",10L))));
        assertEquals(first.decisions(),app.receive("source",event("alias","f",10L)).decisions());
    }

    @Test void decisionWriteFailureRollsBackFactAttributesAliasesHeaderAndEarlierDecision() throws Exception {
        publish("a",rule(V1,RANGE),T);
        publish("b",rule(V1,RANGE),T);
        var app=intake(T,V1);
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db());var s=c.createStatement()) {
            s.execute("CREATE TRIGGER fail_decision BEFORE INSERT ON marketing_qualification_decision WHEN NEW.campaign_id='b' BEGIN SELECT RAISE(ABORT,'injected'); END");
        }
        error("EVENT_STORAGE_FAILURE",()->app.receive("source",event("m","f",10L)));
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db());var s=c.createStatement()) {
            for (var table:List.of("marketing_event_fact","marketing_event_attribute","marketing_event_message","marketing_qualification","marketing_qualification_decision")) {
                try (var rows=s.executeQuery("SELECT count(*) FROM "+table)) {
                    assertTrue(rows.next());
                    assertEquals(0,rows.getInt(1));
                }
            }
            s.execute("DROP TRIGGER fail_decision");
        }
        assertEquals(RECEIVED,app.receive("source",event("m","f",10L)).disposition());
        assertEquals(2,app.receive("source",event("m","f",10L)).decisions().size());
    }

    @Test void concurrentConnectionsFreezeOnceAndReuseOriginalResults() throws Exception {
        publish("a",rule(V1,RANGE),T);
        var apps=List.of(intake(T,V1),intake(T,V1),intake(T,V1),intake(T,V1));
        var go=new CountDownLatch(1);
        try (var pool=Executors.newFixedThreadPool(apps.size())) {
            var futures=new ArrayList<Future<QualificationResult>>();
            for(int i=0;i<apps.size();i++) {
                int n=i;
                futures.add(pool.submit(()->{go.await();return apps.get(n).receive("source",event("m"+n,"f",10L));}));
            }
            go.countDown();
            var results=new ArrayList<QualificationResult>();
            for(var future:futures) {
                results.add(future.get(20,TimeUnit.SECONDS));
            }
            assertEquals(1,results.stream().filter(r->r.disposition()==RECEIVED).count());
            assertEquals(3,results.stream().filter(r->r.disposition()==FACT_REPLAY).count());
            assertTrue(results.stream().allMatch(r->r.receipt().equals(results.getFirst().receipt()) && r.decisions().equals(results.getFirst().decisions())));
            assertEquals(QUALIFIED,results.getFirst().decisions().getFirst().outcome());
        }
    }

    @Test void incompletePersistedDecisionSetFailsClosedAndDoesNotKeepAlias() throws Exception {
        publish("a",rule(V1,RANGE),T);
        var app=intake(T,V1);
        app.receive("source",event("m","f",10L));
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db());var s=c.createStatement()) {
            s.execute("DELETE FROM marketing_qualification_decision");
        }
        error("EVENT_STORAGE_FAILURE",()->app.receive("source",event("alias","f",10L)));
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db());var s=c.createStatement();var rows=s.executeQuery("SELECT count(*) FROM marketing_event_message")) {
            assertTrue(rows.next());
            assertEquals(1,rows.getInt(1));
        }
    }

    @Test void registrationAndIndependentLoginFactsQualifyWithoutImplicitFrequencyPolicy() {
        var registration=new EventSchema("registration.completed",1,"users",Map.of());
        var login=new EventSchema("login.completed",1,"users",Map.of());
        var admin=new PersistentCampaignAdministration(new SqliteCampaignRepository(db()),(s,id,a)->true,
                clock(T),Set.of(registration.eventType(),login.eventType()),List.of(registration,login));
        for (var schema:List.of(registration,login)) {
            String id=schema.eventType();
            admin.createDraft(id,new CampaignConfig(id,100L,0,T,T.plusSeconds(60)),"ops","draft");
            admin.publish(id,1,"ops","publish");
        }
        var app=intake(T,registration,login);
        var registered=app.receive("users",new EventSubmission("registration","users","registration-fact",
                registration.eventType(),1,T,"subject","beneficiary","account",Map.of()));
        assertEquals(QUALIFIED,decision(registered,registration.eventType()).outcome());
        assertEquals(EVENT_TYPE_MISMATCH,decision(registered,login.eventType()).outcome());
        for (int i=0;i<2;i++) {
            var logged=app.receive("users",new EventSubmission("login-"+i,"users","session-"+i,
                    login.eventType(),1,T,"subject","beneficiary","account",Map.of()));
            assertEquals(RECEIVED,logged.disposition());
            assertEquals(QUALIFIED,decision(logged,login.eventType()).outcome());
            assertEquals(EVENT_TYPE_MISMATCH,decision(logged,registration.eventType()).outcome());
        }
    }

    @Test void failedPaymentNotificationCannotQualifySuccessfulPaymentCampaign() {
        publish("paid",rule(V1,RANGE),T);
        var failure=new EventSchema("payment.failed",1,"payments",V1.fields());
        var result=intake(T,V1,failure).receive("source",new EventSubmission("failed","payments","f",
                failure.eventType(),1,T,"subject","beneficiary","account",Map.of("units",10L)));
        assertEquals(RECEIVED,result.disposition());
        assertEquals(EVENT_TYPE_MISMATCH,decision(result,"paid").outcome());
        assertEquals(result.decisions(),intake(T,V1,failure).receive("source",new EventSubmission("failed","payments","f",
                failure.eventType(),1,T,"subject","beneficiary","account",Map.of("units",10L))).decisions());
    }

    @Test void concurrentPublicationAndReceiptHaveOneCoherentSnapshot() throws Exception {
        publish("a",rule(V1,RANGE),T);
        var a=admin(T);
        a.saveDraft("a",rule(V1,new Condition.Comparison("units",EQ,List.of(99L))),2,"ops","edit");
        var app=intake(T,V1);
        var go=new CountDownLatch(1);
        try (var pool=Executors.newFixedThreadPool(2)) {
            var publish=pool.submit(()->{go.await();return a.publish("a",3,"ops","publish");});
            var receive=pool.submit(()->{go.await();return app.receive("source",event("m","f",10L));});
            go.countDown();
            assertEquals(2L,publish.get(20,TimeUnit.SECONDS).number());
            var first=receive.get(20,TimeUnit.SECONDS);
            var decision=decision(first,"a");
            if (decision.eventRevision()==1L) {
                assertEquals(3L,decision.campaignVersion());
                assertEquals(QUALIFIED,decision.outcome());
            } else {
                assertEquals(2L,decision.eventRevision());
                assertEquals(4L,decision.campaignVersion());
                assertEquals(CONDITION_NOT_MATCHED,decision.outcome());
            }
            assertEquals(first.decisions(),intake(T.plusSeconds(1),V1).receive("source",event("m","f",10L)).decisions());
        }
    }
}
