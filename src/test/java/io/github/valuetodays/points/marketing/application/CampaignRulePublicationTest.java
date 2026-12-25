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
import static io.github.valuetodays.points.marketing.domain.Condition.Operator.*;
import static io.github.valuetodays.points.marketing.domain.Condition.Junction.*;

class CampaignRulePublicationTest {
    @TempDir Path directory;
    private static final Instant T = Instant.EPOCH;
    private static final String TYPE = "payment.confirmed";
    private static final EventSchema V1 = new EventSchema(TYPE,1,"payments",Map.of(
            "units",new EventSchema.Field(EventSchema.Kind.INTEGER,true),
            "first",new EventSchema.Field(EventSchema.Kind.BOOLEAN,false)));
    private static final EventSchema V2 = new EventSchema(TYPE,2,"payments",Map.of(
            "units",new EventSchema.Field(EventSchema.Kind.INTEGER,true)));
    private static final Condition FIRST = new Condition.Comparison("first",EQ,List.of(true));
    private static final Condition RANGE = new Condition.Comparison("units",BETWEEN,List.of(Long.MIN_VALUE,Long.MAX_VALUE));

    private Path db() { return directory.resolve("marketing.db"); }
    private SqliteCampaignRepository repo() { return new SqliteCampaignRepository(db()); }
    private PersistentCampaignAdministration app(Instant at, EventSchema... schemas) {
        return new PersistentCampaignAdministration(repo(),(actor,id,action)->actor.equals("ops"),
                Clock.fixed(at,ZoneOffset.UTC),Set.of(TYPE),List.of(schemas));
    }
    private static CampaignConfig config(EventSchema schema,Condition condition) {
        return new CampaignConfig(TYPE,100L,0,T,T.plusSeconds(60),schema,condition);
    }
    private static String error(Runnable action) {
        return assertThrows(CampaignException.class, action::run).code();
    }

    @Test void publishAndReopenTwoImmutableVersionsWithExactTree() {
        var first = config(V1,new Condition.Group(AND,List.of(FIRST,RANGE)));
        var second = config(V2,new Condition.Comparison("units",IN,List.of(9_007_199_254_740_993L,Long.MAX_VALUE)));
        app(T,V1,V2).createDraft("a",first,"ops","first");
        assertEquals(first,app(T,V1,V2).read("a","ops").draft().orElseThrow());
        assertTrue(app(T,V1,V2).preview("a",1,"ops").valid());
        var r1=app(T,V1,V2).publish("a",1,"ops","publish");
        app(T.plusSeconds(1),V1,V2).saveDraft("a",second,2,"ops","second");
        assertEquals(first,app(T.plusSeconds(1),V2).read("a","ops").revisions().getFirst().config());
        var r2=app(T.plusSeconds(1),V2).publish("a",3,"ops","publish");
        var history=repo().loadAll().getFirst();
        assertEquals(List.of(r1,r2),history.revisions());
        assertEquals(first,history.revisionAt(T).orElseThrow().config());
        assertEquals(second,history.revisionAt(T.plusSeconds(1)).orElseThrow().config());
    }

    @Test void invalidRuleDoesNotPublishAndCanBeCorrected() {
        var bad = config(V1,new Condition.Comparison("unknown",EQ,List.of(true)));
        var a=app(T,V1);
        a.createDraft("a",bad,"ops","draft");
        assertEquals(List.of("UNKNOWN_CONDITION_ATTRIBUTE"),a.preview("a",1,"ops").problems());
        assertEquals("INVALID_CONFIG",error(()->a.publish("a",1,"ops","bad")));
        var view=app(T,V1).read("a","ops");
        assertEquals(1,view.version());
        assertEquals(bad,view.draft().orElseThrow());
        assertTrue(view.revisions().isEmpty());
        a.saveDraft("a",config(V1,FIRST),1,"ops","fix");
        assertEquals(config(V1,FIRST),a.publish("a",2,"ops","publish").config());
    }

    @Test void schemaMustBeRegisteredExactlyNotJustTypeOrVersion() {
        var a=app(T,V2);
        a.createDraft("a",config(V1,FIRST),"ops","draft");
        assertEquals(List.of("UNKNOWN_RULE_SCHEMA"),a.preview("a",1,"ops").problems());
        assertEquals("UNKNOWN_RULE_SCHEMA",error(()->a.publish("a",1,"ops","bad")));
        var forged=new EventSchema(TYPE,1,"other",V1.fields());
        a.saveDraft("a",config(forged,FIRST),1,"ops","forge");
        var trusted=app(T,V1);
        assertEquals(List.of("RULE_SCHEMA_MISMATCH"),trusted.preview("a",2,"ops").problems());
        assertEquals("RULE_SCHEMA_MISMATCH",error(()->trusted.publish("a",2,"ops","bad")));
        assertEquals(2,trusted.read("a","ops").version());
        assertTrue(trusted.read("a","ops").revisions().isEmpty());
    }

    @Test void incompleteRulePairAndWrongEventTypeAreInvalidInAggregate() {
        for (var bad : List.of(config(null,FIRST),config(V1,null),
                new CampaignConfig("other",100L,0,T,T.plusSeconds(60),V1,FIRST))) {
            var c=new Campaign("a");
            c.saveDraft(bad,0,T);
            assertFalse(c.previewPublication(1,T).valid());
            assertEquals("INVALID_CONFIG",error(()->c.publish(1,T,"ops","publish")));
            assertEquals(1,c.version());
        }
    }

    @Test void rulePersistenceFailureRollsBackWholeDraft() throws Exception {
        var a=app(T,V1);
        a.createDraft("a",config(V1,FIRST),"ops","draft");
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db());var s=c.createStatement()) {
            s.executeUpdate("CREATE TRIGGER fail_rule BEFORE INSERT ON marketing_campaign_operation WHEN NEW.rule_json IS NOT NULL BEGIN SELECT RAISE(ABORT, 'fail'); END");
        }
        assertThrows(IllegalStateException.class,()->a.saveDraft("a",config(V1,RANGE),1,"ops","edit"));
        assertEquals(1,a.read("a","ops").version());
        assertEquals(config(V1,FIRST),a.read("a","ops").draft().orElseThrow());
    }

    @Test void legacyJournalUpgradesWithoutRewritingHistory() throws Exception {
        var old=new CampaignConfig(TYPE,100L,0,T,T.plusSeconds(60));
        var a=app(T);
        a.createDraft("a",old,"ops","legacy");
        a.publish("a",1,"ops","legacy");
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db());var s=c.createStatement()) {
            boolean column=false;
            try (var rows=s.executeQuery("PRAGMA table_info(marketing_campaign_operation)")) {
                while (rows.next()) {
                    column |= rows.getString("name").equals("rule_json");
                }
            }
            if (column) {
                s.executeUpdate("ALTER TABLE marketing_campaign_operation DROP COLUMN rule_json");
            }
        }
        var upgraded=app(T.plusSeconds(1),V1);
        assertEquals(old,upgraded.read("a","ops").revisions().getFirst().config());
        upgraded.saveDraft("a",config(V1,FIRST),2,"ops","rule");
        upgraded.publish("a",3,"ops","publish");
        assertEquals(List.of(old,config(V1,FIRST)),repo().loadAll().getFirst().revisions().stream()
                .map(CampaignRevision::config).toList());
    }

    @Test void corruptRuleJsonFailsClosedOnRead() throws Exception {
        var a=app(T,V1);
        a.createDraft("a",config(V1,FIRST),"ops","draft");
        a.publish("a",1,"ops","publish");
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db());var s=c.createStatement()) {
            s.executeUpdate("UPDATE marketing_campaign_operation SET rule_json = '{\"schema\":null,\"condition\":{\"op\":\"SCRIPT\"}}' WHERE op_version=1");
        }
        assertThrows(IllegalStateException.class,()->repo().find("a"));
    }

    @Test void unregisteredRuleCannotPublishThroughLegacyApplication() {
        var a=new PersistentCampaignAdministration(repo(),(actor,id,action)->true,Clock.fixed(T,ZoneOffset.UTC),Set.of(TYPE));
        a.createDraft("a",config(V1,FIRST),"ops","draft");
        assertEquals("UNKNOWN_RULE_SCHEMA",error(()->a.publish("a",1,"ops","publish")));
        assertTrue(a.read("a","ops").revisions().isEmpty());
    }
}
