package io.github.valuetodays.points.marketing.domain;

import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.valuetodays.points.marketing.domain.CampaignMatch.Outcome.*;

class CampaignEventMatcherTest {
    private static final Instant BASE = Instant.parse("2026-12-25T00:00:00Z");
    private static final String PAY = "payment.confirmed";
    private static final String REG = "registration.completed";
    private final CampaignEventMatcher matcher = new CampaignEventMatcher();

    private static Instant at(long seconds) { return BASE.plusSeconds(seconds); }

    private static Campaign publish(Campaign campaign, String type, long units, long start, long end, long time) {
        campaign.saveDraft(new CampaignConfig(type,units,0,at(start),at(end)),campaign.version(),at(time),"ops","draft");
        campaign.publish(campaign.version(),at(time),"ops","publish");
        return campaign;
    }

    private static Campaign published(String id) {
        return publish(new Campaign(id),PAY,100,10,100,0);
    }

    private static EventReceipt receipt(String type,Instant happened,Instant received) {
        return new EventReceipt(new BusinessEvent(new BusinessEvent.MessageIdentity("source","m"),
                new BusinessEvent.FactIdentity("business","f"),type,1,happened,received,"subject","beneficiary","account",Map.of()),received);
    }

    private CampaignMatch evaluate(Campaign campaign,String type,Instant happened,Instant received) {
        return matcher.evaluate(receipt(type,happened,received),List.of(campaign)).getFirst();
    }

    @Test void exactStartInclusiveEndExclusiveAtBothTimes() {
        var c=published("a");
        assertEquals(EVENT_NOT_ACTIVE,evaluate(c,PAY,at(10).minusNanos(1000),at(10)).outcome());
        assertEquals(MATCHED,evaluate(c,PAY,at(10),at(100).minusNanos(1000)).outcome());
        assertEquals(RECEIPT_NOT_ACTIVE,evaluate(c,PAY,at(10),at(100)).outcome());
        assertEquals(EVENT_NOT_ACTIVE,evaluate(c,PAY,at(100),at(100)).outcome());
    }

    @Test void draftAndUnpublishedHistoryDoNotBackdate() {
        var c=new Campaign("a");
        c.saveDraft(new CampaignConfig(PAY,100L,0,at(0),at(100)),0,at(1),"ops","draft");
        assertEquals(NO_PUBLISHED_REVISION,evaluate(c,PAY,at(2),at(3)).outcome());
        c.publish(c.version(),at(5),"ops","publish");
        var result=evaluate(c,PAY,at(4),at(6));
        assertEquals(NO_PUBLISHED_REVISION,result.outcome());
        assertTrue(result.eventRevision().isEmpty());
        assertEquals(MATCHED,evaluate(c,PAY,at(5),at(6)).outcome());
    }

    @Test void eventUsesOccurrenceRevisionNotLatestTriggerOrReward() {
        var c=published("a");
        publish(c,REG,999,10,100,30);
        var result=evaluate(c,PAY,at(20),at(35));
        assertEquals(MATCHED,result.outcome());
        assertEquals(1,result.eventRevision().orElseThrow().number());
        assertEquals(100L,result.eventRevision().orElseThrow().config().fixedRewardUnits());
        assertEquals(EVENT_TYPE_MISMATCH,evaluate(c,REG,at(20),at(35)).outcome());
        assertEquals(MATCHED,evaluate(c,REG,at(30),at(35)).outcome());
        assertEquals(2,evaluate(c,REG,at(30),at(35)).eventRevision().orElseThrow().number());
    }

    @Test void explicitPauseAtEitherBoundaryRejectsAndResumeDoesNotBackdate() {
        var c=published("a");
        c.pause(c.version(),at(30),"ops","pause");
        c.resume(c.version(),at(40),"ops","resume");
        assertEquals(RECEIPT_NOT_ACTIVE,evaluate(c,PAY,at(20),at(30)).outcome());
        assertEquals(EVENT_NOT_ACTIVE,evaluate(c,PAY,at(30),at(40)).outcome());
        assertEquals(EVENT_NOT_ACTIVE,evaluate(c,PAY,at(39),at(41)).outcome());
        assertEquals(MATCHED,evaluate(c,PAY,at(40),at(40)).outcome());
        assertEquals(MATCHED,evaluate(c,PAY,at(20),at(40)).outcome());
    }

    @Test void publicationDuringPauseDoesNotResume() {
        var c=published("a");
        c.pause(c.version(),at(20),"ops","pause");
        publish(c,PAY,200,10,100,30);
        assertEquals(EVENT_NOT_ACTIVE,evaluate(c,PAY,at(31),at(32)).outcome());
        c.resume(c.version(),at(40),"ops","resume");
        assertEquals(MATCHED,evaluate(c,PAY,at(40),at(40)).outcome());
    }

    @Test void terminationBlocksNewAcceptanceButLaterTerminationDoesNotChangeEarlierPreview() {
        var c=published("a");
        c.end(c.version(),at(40),"ops","end");
        assertEquals(RECEIPT_NOT_ACTIVE,evaluate(c,PAY,at(20),at(40)).outcome());
        assertEquals(MATCHED,evaluate(c,PAY,at(20),at(39)).outcome());
    }

    @Test void currentWindowGateDoesNotReplaceHistoricalWindow() {
        var c=published("a");
        publish(c,PAY,200,50,150,30);
        assertEquals(RECEIPT_NOT_ACTIVE,evaluate(c,PAY,at(20),at(35)).outcome());
        assertEquals(MATCHED,evaluate(c,PAY,at(20),at(50)).outcome());
        assertEquals(EVENT_NOT_ACTIVE,evaluate(c,PAY,at(40),at(50)).outcome());
    }

    @Test void latestDraftAndChangesAfterReceiptAreIgnored() {
        var c=published("a");
        c.saveDraft(new CampaignConfig(REG,900L,0,at(10),at(100)),c.version(),at(30),"ops","draft");
        assertEquals(MATCHED,evaluate(c,PAY,at(20),at(35)).outcome());
        c.publish(c.version(),at(40),"ops","publish");
        assertEquals(1,evaluate(c,PAY,at(20),at(35)).eventRevision().orElseThrow().number());
    }

    @Test void multiCampaignReturnsStableUniqueExplanationsAndImmutableList() {
        var a=published("a"); var z=published("z");
        var b=publish(new Campaign("b"),REG,100,10,100,0);
        var results=matcher.evaluate(receipt(PAY,at(20),at(21)),List.of(z,b,a));
        assertEquals(List.of("a","b","z"),results.stream().map(CampaignMatch::campaignId).toList());
        assertEquals(List.of(MATCHED,EVENT_TYPE_MISMATCH,MATCHED),results.stream().map(CampaignMatch::outcome).toList());
        assertThrows(UnsupportedOperationException.class,results::clear);
        assertThrows(CampaignException.class,()->matcher.evaluate(receipt(PAY,at(20),at(21)),List.of(a,a)));
        assertTrue(matcher.evaluate(receipt(PAY,at(20),at(21)),List.of()).isEmpty());
    }

    @Test void invalidReceiptTimesRejectedEvenWhenCatalogEmpty() {
        var error=assertThrows(EventException.class,()->matcher.evaluate(receipt(PAY,at(20),at(19)),List.of()));
        assertEquals("INVALID_RECEIPT_TIME",error.code());
        assertEquals("INVALID_RECEIPT_TIME",assertThrows(EventException.class,
                ()->matcher.evaluate(receipt(PAY,at(20),at(21).plusNanos(1)),List.of())).code());
    }

    @Test void sameTimestampPublicationAndPauseUseExistingOperationOrder() {
        var c=published("a");
        publish(c,REG,200,10,100,30);
        c.pause(c.version(),at(30),"ops","pause");
        assertEquals(EVENT_NOT_ACTIVE,evaluate(c,REG,at(30),at(30)).outcome());
        c.resume(c.version(),at(30),"ops","resume");
        assertEquals(MATCHED,evaluate(c,REG,at(30),at(30)).outcome());
    }
}
