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
import static io.github.valuetodays.points.marketing.domain.FrequencyPolicy.Period.*;

class CampaignFrequencyPublicationTest {
    @TempDir Path directory;
    private static final Instant T=Instant.EPOCH;
    private static final String TYPE="login.completed";
    private Path db() { return directory.resolve("marketing.db"); }
    private SqliteCampaignRepository repo() { return new SqliteCampaignRepository(db()); }
    private PersistentCampaignAdministration app(Instant at) {
        return new PersistentCampaignAdministration(repo(),(actor,id,action)->true,
                Clock.fixed(at,ZoneOffset.UTC),Set.of(TYPE));
    }
    private static FrequencyPolicy day(long max) { return new FrequencyPolicy(DAY,max,"UTC"); }
    private static FrequencyPolicy month(long max) { return new FrequencyPolicy(MONTH,max,"UTC"); }
    private static CampaignConfig config(FrequencyPolicy... policies) {
        return new CampaignConfig(TYPE,100L,0,T,T.plusSeconds(86400),null,null,List.of(policies));
    }
    private static void first(Campaign c, CampaignConfig config) {
        c.saveDraft(config,0,T);
        c.publish(1,T,"ops","publish");
    }
    @Test void immutableCanonicalConfiguration() {
        var input=new ArrayList<>(List.of(month(20),day(3)));
        var cfg=new CampaignConfig(TYPE,100L,0,T,T.plusSeconds(86400),null,null,input);
        input.clear();
        assertEquals(List.of(day(3),month(20)),cfg.frequencyPolicies());
        assertThrows(UnsupportedOperationException.class,()->cfg.frequencyPolicies().clear());
    }
    @Test void duplicatePeriodsRejectedAtPublication() {
        var c=new Campaign("a");
        c.saveDraft(config(day(3),day(5)),0,T);
        assertEquals(List.of("DUPLICATE_FREQUENCY_PERIOD"),c.previewPublication(1,T).problems());
        assertEquals("INVALID_CONFIG",assertThrows(CampaignException.class,()->c.publish(1,T,"ops","bad")).code());
        assertEquals(1,c.version());
    }
    @Test void mixedZonesRejectedAtPublication() {
        var c=new Campaign("a");
        c.saveDraft(config(day(3),new FrequencyPolicy(MONTH,20,"Asia/Shanghai")),0,T);
        assertEquals(List.of("FREQUENCY_ZONE_MISMATCH"),c.previewPublication(1,T).problems());
    }
    @Test void changingPeriodSetOrZoneAfterPublicationRejected() {
        for (var cfg:List.of(config(day(3)),config(day(3),month(20),new FrequencyPolicy(WEEK,5,"UTC")),
                config(day(3),new FrequencyPolicy(WEEK,20,"UTC")),
                config(new FrequencyPolicy(DAY,3,"Asia/Shanghai"),new FrequencyPolicy(MONTH,20,"Asia/Shanghai")))) {
            var c=new Campaign("a");
            first(c,config(day(3),month(20)));
            c.saveDraft(cfg,2,T.plusSeconds(1));
            assertFalse(c.previewPublication(3,T.plusSeconds(1)).valid());
            assertThrows(CampaignException.class,()->c.publish(3,T.plusSeconds(1),"ops","bad"));
            assertEquals(3,c.version());
            assertEquals(1,c.revisions().size());
        }
    }
    @Test void historicalMaximumsAndRuleOrderSurviveReopen() {
        var a=app(T);
        var old=config(month(20),day(3));
        var next=config(day(1),month(Long.MAX_VALUE));
        a.createDraft("a",old,"ops","draft");
        assertEquals(old,a.read("a","ops").draft().orElseThrow());
        a.publish("a",1,"ops","publish");
        var b=app(T.plusSeconds(1));
        b.saveDraft("a",next,2,"ops","change max");
        assertTrue(b.preview("a",3,"ops").valid());
        b.publish("a",3,"ops","publish");
        var history=repo().find("a").orElseThrow();
        assertEquals(old,history.revisionAt(T).orElseThrow().config());
        assertEquals(next,history.revisionAt(T.plusSeconds(1)).orElseThrow().config());
    }
    @Test void legacyJournalDoesNotAcquireNewLimits() throws Exception {
        var a=app(T);
        a.createDraft("a",config(),"ops","legacy");
        a.publish("a",1,"ops","publish");
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db());var s=c.createStatement()) {
            boolean column=false;
            try (var rows=s.executeQuery("PRAGMA table_info(marketing_campaign_operation)")) {
                while (rows.next()) {
                    column |= rows.getString("name").equals("frequency_json");
                }
            }
            if (column) {
                s.executeUpdate("ALTER TABLE marketing_campaign_operation DROP COLUMN frequency_json");
            }
        }
        var b=app(T.plusSeconds(1));
        assertEquals(config(),b.read("a","ops").revisions().getFirst().config());
        b.saveDraft("a",config(day(3)),2,"ops","add");
        assertFalse(b.preview("a",3,"ops").valid());
        assertThrows(CampaignException.class,()->b.publish("a",3,"ops","bad"));
        assertEquals(3,b.read("a","ops").version());
    }
    @Test void historicalCountsRetainedWhenMaximumChanges() {
        var a=app(T);
        a.createDraft("a",config(day(3),month(20)),"ops","draft");
        a.publish("a",1,"ops","publish");
        var b=app(T.plusSeconds(1));
        b.saveDraft("a",config(day(1),month(20)),2,"ops","lower maximum");
        b.publish("a",3,"ops","publish");
        var c=repo().find("a").orElseThrow();
        var event=new BusinessEvent(new BusinessEvent.MessageIdentity("source","msg"),
                new BusinessEvent.FactIdentity("domain","new"),TYPE,1,T.plusSeconds(2),T.plusSeconds(2),
                "subject","b","account",Map.of());
        var history=List.of(new FrequencyParticipation("a","b",new BusinessEvent.FactIdentity("domain","old"),
                T,FrequencyParticipation.State.UNKNOWN));
        var evaluator=new FrequencyEvaluator();
        var old=evaluator.assessAll("a",event,c.revisions().getFirst().config().frequencyPolicies(),history);
        var next=evaluator.assessAll("a",event,c.revisions().getLast().config().frequencyPolicies(),history);
        assertTrue(old.available());
        assertFalse(next.available());
        assertEquals(List.of(1L,1L),next.assessments().stream().map(FrequencyAssessment::used).toList());
        assertTrue(evaluator.assessAll("a",event,List.of(),history).available());
        assertThrows(CampaignException.class,()->evaluator.assessAll("a",event,List.of(day(1),day(2)),history));
    }

    @Test void corruptedJournalRejected() throws Exception {
        var a=app(T);
        a.createDraft("a",config(day(3)),"ops","draft");
        a.publish("a",1,"ops","publish");
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db());var s=c.createStatement()) {
            s.executeUpdate("UPDATE marketing_campaign_operation SET frequency_json='{}' WHERE op_version=1");
        }
        assertThrows(IllegalStateException.class,()->repo().find("a"));
    }
    @Test void draftWriteFailureRollsBack() throws Exception {
        var a=app(T);
        a.createDraft("a",config(day(3)),"ops","draft");
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db());var s=c.createStatement()) {
            s.executeUpdate("CREATE TRIGGER fail_frequency BEFORE INSERT ON marketing_campaign_operation WHEN NEW.frequency_json IS NOT NULL BEGIN SELECT RAISE(ABORT,'fail'); END");
        }
        assertThrows(IllegalStateException.class,()->a.saveDraft("a",config(day(1)),1,"ops","edit"));
        assertEquals(1,a.read("a","ops").version());
        assertEquals(config(day(3)),a.read("a","ops").draft().orElseThrow());
    }
}
