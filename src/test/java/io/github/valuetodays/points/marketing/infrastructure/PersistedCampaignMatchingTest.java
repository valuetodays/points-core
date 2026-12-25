package io.github.valuetodays.points.marketing.infrastructure;

import io.github.valuetodays.points.marketing.application.*;
import io.github.valuetodays.points.marketing.domain.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.valuetodays.points.marketing.domain.CampaignMatch.Outcome.*;

class PersistedCampaignMatchingTest {
    @TempDir Path root;
    private static final Instant T=Instant.parse("2026-12-25T00:00:00Z");

    private static void publish(SqliteCampaignRepository repo,String id,String type,long units,Instant at) {
        var campaign=repo.find(id).orElseThrow();
        repo.change(id,campaign.version(), c->{c.saveDraft(new CampaignConfig(type,units,0,T,T.plusSeconds(100)),c.version(),at,"ops","draft");return null;});
        repo.change(id,campaign.version()+1,c->c.publish(c.version(),at,"ops","publish"));
    }

    @Test void originalReceiptAndPersistedHistoriesAreUsedAfterReopen() {
        var db=root.resolve("marketing.db");
        var repo=new SqliteCampaignRepository(db);
        repo.create("z"); repo.create("a"); repo.create("not-published");
        publish(repo,"z","payment.confirmed",100,T);
        publish(repo,"a","registration.completed",200,T);
        var at=T.plusSeconds(20);
        var clock=Clock.fixed(at,ZoneOffset.UTC);
        var schema=new EventSchema("payment.confirmed",1,"payments",Map.of());
        var intake=new PersistentEventIntake(new BusinessEventValidator((s,e)->true,clock,List.of(schema)),
                new SqliteEventReceiptRepository(db,clock));
        var input=new EventSubmission("m","payments","f","payment.confirmed",1,T.plusSeconds(10),"subject","beneficiary","account",Map.of());
        var receipt=intake.receive("source",input).receipt();

        publish(repo,"z","registration.completed",900,T.plusSeconds(30));
        repo.change("z",4,c->{c.end(c.version(),T.plusSeconds(40),"ops","end");return null;});
        var lateClock=Clock.fixed(T.plusSeconds(50),ZoneOffset.UTC);
        var replay=new PersistentEventIntake(new BusinessEventValidator((s,e)->true,lateClock,List.of(schema)),
                new SqliteEventReceiptRepository(db,lateClock)).receive("source",input);
        assertEquals(receipt,replay.receipt());
        var results=new CampaignMatchPreview(new SqliteCampaignRepository(db)).evaluate(replay.receipt());
        assertEquals(List.of("a","not-published","z"),results.stream().map(CampaignMatch::campaignId).toList());
        assertEquals(List.of(EVENT_TYPE_MISMATCH,NO_PUBLISHED_REVISION,MATCHED),results.stream().map(CampaignMatch::outcome).toList());
        assertEquals(1,results.getLast().eventRevision().orElseThrow().number());
        assertEquals(100L,results.getLast().eventRevision().orElseThrow().config().fixedRewardUnits());
        assertEquals(5,new SqliteCampaignRepository(db).find("z").orElseThrow().version());
    }

    @Test void loadAllReturnsDetachedHistoriesAndIncludesUnpublishedCampaigns() {
        var repo=new SqliteCampaignRepository(root.resolve("marketing.db"));
        repo.create("b"); repo.create("a");
        publish(repo,"b","payment.confirmed",100,T);
        var snapshot=repo.loadAll();
        assertEquals(List.of("a","b"),snapshot.stream().map(Campaign::id).toList());
        assertEquals(0,snapshot.getFirst().version());
        repo.change("b",2,c->{c.pause(c.version(),T.plusSeconds(1),"ops","pause");return null;});
        assertEquals(Campaign.Status.ACTIVE,snapshot.getLast().statusAt(T.plusSeconds(2)));
        assertEquals(Campaign.Status.PAUSED,repo.loadAll().getLast().statusAt(T.plusSeconds(2)));
        assertThrows(UnsupportedOperationException.class,snapshot::clear);
    }
}
