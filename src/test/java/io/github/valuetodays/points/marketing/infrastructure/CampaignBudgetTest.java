package io.github.valuetodays.points.marketing.infrastructure;

import io.github.valuetodays.points.domain.SourceRef;
import io.github.valuetodays.points.domain.UsageScope;
import io.github.valuetodays.points.marketing.application.PersistentCampaignAdministration;
import io.github.valuetodays.points.marketing.domain.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CampaignBudgetTest {
    @TempDir Path directory;
    private static final Instant T=Instant.parse("2026-12-25T00:00:00Z");
    private static final RewardSettings SETTINGS=new RewardSettings("gift",new SourceRef("marketing","campaign","welcome"),
            UsageScope.ANY,null,null,null,0);

    private CampaignConfig config(Long maximum) {
        return new CampaignConfig("registration.completed",100L,2,T,T.plusSeconds(3600),
                null,null,List.of(),null,null,SETTINGS,maximum);
    }

    private Path db() {
        return directory.resolve("marketing.sqlite");
    }

    private SqliteCampaignRepository open() {
        return new SqliteCampaignRepository(db());
    }

    private PersistentCampaignAdministration app(Instant at) {
        return new PersistentCampaignAdministration(open(),(actor,id,action)->actor.equals("ops"),
                Clock.fixed(at,ZoneOffset.UTC),Set.of("registration.completed"));
    }

    @Test void exactBudgetAndOldVersionsSurviveReopenAndEdit() {
        app(T).createDraft("welcome",config(Long.MAX_VALUE),"ops","draft");
        assertEquals(Long.MAX_VALUE,open().find("welcome").orElseThrow().draft().orElseThrow().budgetMaximumUnits());
        app(T).publish("welcome",1,"ops","publish");
        var later=app(T.plusSeconds(2));
        later.saveDraft("welcome",config(0L),2,"ops","edit");
        assertEquals(Long.MAX_VALUE,open().find("welcome").orElseThrow().revisions().getFirst().config().budgetMaximumUnits());
        later.publish("welcome",3,"ops","publish");
        var c=open().find("welcome").orElseThrow();
        assertEquals(2,c.revisions().size());
        assertEquals(Long.MAX_VALUE,c.revisionAt(T).orElseThrow().config().budgetMaximumUnits());
        assertEquals(0L,c.revisionAt(T.plusSeconds(2)).orElseThrow().config().budgetMaximumUnits());
        assertEquals(SETTINGS,c.revisions().getLast().config().rewardSettings());
        assertEquals(2,c.revisions().getLast().config().scale());
    }

    @Test void negativeDraftPreviewAndPublishRejectWithoutChangingHistory() {
        app(T).createDraft("welcome",config(-1L),"ops","draft");
        assertEquals(-1L,open().find("welcome").orElseThrow().draft().orElseThrow().budgetMaximumUnits());
        assertEquals(List.of("INVALID_BUDGET"),app(T).preview("welcome",1,"ops").problems());
        assertEquals("INVALID_CONFIG",assertThrows(CampaignException.class,()->app(T).publish("welcome",1,"ops","invalid")).code());
        var c=open().find("welcome").orElseThrow();
        assertEquals(1,c.version());
        assertTrue(c.revisions().isEmpty());
        assertEquals(-1L,c.draft().orElseThrow().budgetMaximumUnits());
    }

    @Test void domainRejectsNegativeBudgetEvenWithoutRepository() {
        var c=new Campaign("welcome");
        c.saveDraft(config(-1L),0,T);
        assertEquals(List.of("INVALID_BUDGET"),c.previewPublication(1,T).problems());
        assertEquals("INVALID_CONFIG",assertThrows(CampaignException.class,()->c.publish(1,T,"ops","reject")).code());
        assertEquals(1,c.version());
    }

    @Test void unlimitedAndZeroAreDistinctAndOldConstructorIsUnlimited() {
        var legacy=new CampaignConfig("registration.completed",100L,2,T,T.plusSeconds(3600));
        assertNull(legacy.budgetMaximumUnits());
        app(T).createDraft("welcome",config(0L),"ops","draft");
        app(T).publish("welcome",1,"ops","publish");
        var later=app(T.plusSeconds(2));
        later.saveDraft("welcome",config(null),2,"ops","unlimited");
        later.publish("welcome",3,"ops","publish");
        var revisions=open().find("welcome").orElseThrow().revisions();
        assertEquals(0L,revisions.getFirst().config().budgetMaximumUnits());
        assertNull(revisions.getLast().config().budgetMaximumUnits());
    }

    @Test void oldJournalMigrationDoesNotInventABudget() throws Exception {
        app(T).createDraft("welcome",config(null),"ops","draft");
        app(T).publish("welcome",1,"ops","publish");
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db());var s=c.createStatement()) {
            s.executeUpdate("ALTER TABLE marketing_campaign_operation DROP COLUMN budget_maximum_units");
        }
        var legacy=open().find("welcome").orElseThrow();
        assertNull(legacy.revisions().getFirst().config().budgetMaximumUnits());
        assertEquals(SETTINGS,legacy.revisions().getFirst().config().rewardSettings());
        assertEquals(2,legacy.version());
        var later=app(T.plusSeconds(1));
        later.saveDraft("welcome",config(900L),2,"ops","bounded");
        later.publish("welcome",3,"ops","publish");
        assertEquals(900L,open().find("welcome").orElseThrow().revisions().getLast().config().budgetMaximumUnits());
    }

    @Test void sqliteRejectsNonIntegerOrNonDraftBudgetAndReplayRejectsCorruption() throws Exception {
        app(T).createDraft("welcome",config(100L),"ops","draft");
        app(T).publish("welcome",1,"ops","publish");
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db());var s=c.createStatement()) {
            assertThrows(SQLException.class,()->s.executeUpdate("UPDATE marketing_campaign_operation SET budget_maximum_units=1.5 WHERE op_version=1"));
            assertThrows(SQLException.class,()->s.executeUpdate("UPDATE marketing_campaign_operation SET budget_maximum_units=5 WHERE op_version=2"));
            s.execute("PRAGMA ignore_check_constraints=ON");
            s.executeUpdate("UPDATE marketing_campaign_operation SET budget_maximum_units=1.5 WHERE op_version=1");
        }
        assertThrows(IllegalStateException.class,()->open().find("welcome"));
    }

    @Test void budgetSettingsRemainIndependentFromProportionalRewardAndFrequency() {
        var schema=new EventSchema("payment.confirmed",1,"payments",Map.of(
                "paid",new EventSchema.Field(EventSchema.Kind.INTEGER,true),
                "currency",new EventSchema.Field(EventSchema.Kind.TEXT,true),
                "scale",new EventSchema.Field(EventSchema.Kind.INTEGER,true)));
        var binding=new PaymentFactBinding(schema,"paid","currency","scale");
        var policy=new RewardPolicy.Proportional("CNY",2,2,5,2,100L,5000L);
        var cfg=new CampaignConfig(schema.eventType(),null,2,T,T.plusSeconds(3600),null,null,
                List.of(new FrequencyPolicy(FrequencyPolicy.Period.ONCE,1,"UTC")),policy,binding,SETTINGS,10000L);
        var app=new PersistentCampaignAdministration(open(),(actor,id,action)->actor.equals("ops"),
                Clock.fixed(T,ZoneOffset.UTC),Set.of(schema.eventType()),List.of(schema),List.of(binding));
        app.createDraft("p",cfg,"ops","draft");
        app.publish("p",1,"ops","publish");
        assertEquals(cfg,open().find("p").orElseThrow().revisions().getFirst().config());
    }
}
