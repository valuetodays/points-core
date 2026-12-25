package io.github.valuetodays.points.marketing.infrastructure;

import io.github.valuetodays.points.domain.SourceRef;
import io.github.valuetodays.points.domain.UsageScope;
import io.github.valuetodays.points.marketing.domain.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class RewardSettingsTest {
    @TempDir Path directory;
    private static final Instant T=Instant.parse("2026-12-25T00:00:00Z");
    private static final SourceRef SOURCE=new SourceRef("marketing","campaign","welcome");
    private static final UsageScope SCOPE=UsageScope.only(List.of("video","image"));

    private CampaignConfig config(RewardSettings settings) {
        return new CampaignConfig("registration.completed",100L,0,T,T.plusSeconds(3600),
                null,null,List.of(),null,null,settings);
    }

    private SqliteCampaignRepository open() {
        return new SqliteCampaignRepository(directory.resolve("marketing.sqlite"));
    }

    private void save(long version,RewardSettings settings,Instant at) {
        open().change("welcome",version,c->{
            c.saveDraft(config(settings),version,at,"ops","draft");
            return null;
        });
    }

    private void publish(long version,Instant at) {
        open().change("welcome",version,c->c.publish(version,at,"ops","publish"));
    }

    @Test void permanentStackableAndRelativeExclusiveRetainTheirOwnVersions() {
        var permanent=new RewardSettings("gift",SOURCE,UsageScope.ANY,null,null,null,0);
        var relative=new RewardSettings("promotion",SOURCE,SCOPE,null,Duration.ofDays(30),"welcome-group",9);
        open().create("welcome");
        save(0,permanent,T);
        assertEquals(permanent,open().find("welcome").orElseThrow().draft().orElseThrow().rewardSettings());
        publish(1,T);
        save(2,relative,T.plusSeconds(5));
        publish(3,T.plusSeconds(5));
        var history=open().find("welcome").orElseThrow().revisions();
        assertEquals(permanent,history.get(0).config().rewardSettings());
        assertEquals(relative,history.get(1).config().rewardSettings());
    }

    @Test void fixedExpiryScopeAndSignedPriorityRoundTrip() {
        var fixed=new RewardSettings("gift",SOURCE,SCOPE,T.plusSeconds(1800),null,"group",Integer.MIN_VALUE);
        open().create("welcome");
        save(0,fixed,T);
        publish(1,T);
        assertEquals(fixed,open().find("welcome").orElseThrow().revisions().getFirst().config().rewardSettings());
    }

    @Test void noLegacySettingsAreInvented() {
        open().create("welcome");
        save(0,null,T);
        publish(1,T);
        assertNull(open().find("welcome").orElseThrow().revisions().getFirst().config().rewardSettings());
    }

    @Test void invalidAttributesAndCombinationAreRejected() {
        for (Runnable action:List.<Runnable>of(
                ()->new RewardSettings("",SOURCE,SCOPE,null,null,null,0),
                ()->new RewardSettings("gift",null,SCOPE,null,null,null,0),
                ()->new RewardSettings("gift",SOURCE,null,null,null,null,0),
                ()->new RewardSettings("gift",SOURCE,SCOPE,T,Duration.ofDays(1),null,0),
                ()->new RewardSettings("gift",SOURCE,SCOPE,null,Duration.ZERO,null,0),
                ()->new RewardSettings("gift",SOURCE,SCOPE,null,Duration.ofNanos(1),null,0),
                ()->new RewardSettings("gift",SOURCE,SCOPE,T.plusNanos(1),null,null,0),
                ()->new RewardSettings("gift",SOURCE,SCOPE,null,null," ",0))) {
            assertThrows(CampaignException.class,action::run);
        }
    }
}
