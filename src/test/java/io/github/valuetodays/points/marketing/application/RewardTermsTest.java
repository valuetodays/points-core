package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.marketing.domain.*;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.valuetodays.points.marketing.domain.RewardCalculation.Status.*;

class RewardTermsTest {
    private static final Instant EVENT=Instant.parse("2026-12-25T10:00:00Z");
    private static final Instant RECEIVED=EVENT.plusSeconds(60);
    private static final SourceRef SOURCE=new SourceRef("marketing","registration","welcome-1");
    private static final RewardCalculation REWARD_100=new RewardCalculation(REWARD,100,0);

    @Test void registrationGiftPermanentAndImmediate() {
        var terms=new RewardTerms("gift",SOURCE,UsageScope.ANY,null,null);
        var item=terms.materialize(REWARD_100,EVENT,RECEIVED).orElseThrow();
        assertEquals(new Quantity(100,0),item.quantity());
        assertEquals(ValidityIntent.IMMEDIATE_PERMANENT,item.validity());
        assertEquals("gift",item.nature());
        assertEquals(SOURCE,item.source());
        assertEquals(UsageScope.ANY,item.scope());
        assertEquals(AssetState.AVAILABLE,item.validity().resolve(RECEIVED).stateAt(RECEIVED.plus(Duration.ofDays(365))));
    }

    @Test void campaignFixedCutoffIncludesStartAndExcludesEnd() {
        var expires=Instant.parse("2027-01-01T00:00:00Z");
        var terms=new RewardTerms("gift",new SourceRef("marketing","campaign","year-end"),UsageScope.ANY,expires,null);
        var item=terms.materialize(REWARD_100,EVENT,RECEIVED).orElseThrow();
        assertNull(item.validity().requestedStart());
        assertEquals(expires,item.validity().expiresAt());
        var window=item.validity().resolve(RECEIVED);
        assertEquals(AssetState.AVAILABLE,window.stateAt(expires.minusNanos(1000)));
        assertEquals(AssetState.EXPIRED,window.stateAt(expires));
    }

    @Test void rechargeGiftThirtyElapsedDaysFromEventNotReceiptOrRetry() {
        var terms=new RewardTerms("gift",new SourceRef("marketing","recharge","payment-1"),UsageScope.ANY,null,Duration.ofDays(30));
        var item=terms.materialize(REWARD_100,EVENT,RECEIVED).orElseThrow();
        var expiry=Instant.parse("2027-01-24T10:00:00Z");
        assertEquals(expiry,item.validity().expiresAt());
        var retry=EVENT.plus(Duration.ofDays(20));
        assertEquals(retry,item.validity().resolve(retry).effectiveAt());
        assertEquals(expiry,item.validity().resolve(retry).intent().expiresAt());
        assertEquals(item,terms.materialize(REWARD_100,EVENT,RECEIVED).orElseThrow());
        assertEquals("INVALID_VALIDITY",assertThrows(DomainException.class,()->item.validity().resolve(expiry)).code());
    }

    @Test void lateFirstReceiptNeverExtendsExpiredReward() {
        var relative=new RewardTerms("gift",SOURCE,UsageScope.ANY,null,Duration.ofDays(30));
        var fixed=new RewardTerms("gift",SOURCE,UsageScope.ANY,EVENT.plus(Duration.ofDays(30)),null);
        for (var terms:List.of(relative,fixed)) {
            assertEquals("REWARD_EXPIRED",assertThrows(CampaignException.class,
                    ()->terms.materialize(REWARD_100,EVENT,EVENT.plus(Duration.ofDays(30)))).code());
        }
    }

    @Test void natureSourceAndPurposeRemainIndependent() {
        var source=new SourceRef("marketing","campaign","spring");
        var scope=UsageScope.only(List.of("video","image"));
        var item=new RewardTerms("promotion",source,scope,null,null)
                .materialize(new RewardCalculation(REWARD,12345,2),EVENT,RECEIVED).orElseThrow();
        assertEquals("promotion",item.nature());
        assertEquals(source,item.source());
        assertEquals(new Quantity(12345,2),item.quantity());
        assertEquals(scope,item.scope());
        assertTrue(item.scope().matches("video"));
        assertFalse(item.scope().matches("audio"));
    }

    @Test void zeroOrBelowMinimumDoesNotMakeGrantItem() {
        var terms=new RewardTerms("gift",SOURCE,UsageScope.ANY,null,null);
        assertTrue(terms.materialize(new RewardCalculation(ZERO_REWARD,0,2),EVENT,RECEIVED).isEmpty());
        assertTrue(terms.materialize(new RewardCalculation(BELOW_MINIMUM,0,2),EVENT,RECEIVED).isEmpty());
    }

    @Test void invalidTermsRejected() {
        for (Runnable action:List.<Runnable>of(
                ()->new RewardTerms("",SOURCE,UsageScope.ANY,null,null),
                ()->new RewardTerms("gift",null,UsageScope.ANY,null,null),
                ()->new RewardTerms("gift",SOURCE,null,null,null),
                ()->new RewardTerms("gift",SOURCE,UsageScope.ANY,EVENT,Duration.ofDays(1)),
                ()->new RewardTerms("gift",SOURCE,UsageScope.ANY,null,Duration.ZERO),
                ()->new RewardTerms("gift",SOURCE,UsageScope.ANY,null,Duration.ofNanos(1)),
                ()->new RewardTerms("gift",SOURCE,UsageScope.ANY,EVENT.plusNanos(1),null))) {
            assertEquals("INVALID_REWARD_TERMS",assertThrows(CampaignException.class,action::run).code());
        }
    }

    @Test void invalidEventTimeOrOverflowRejected() {
        var terms=new RewardTerms("gift",SOURCE,UsageScope.ANY,null,Duration.ofDays(30));
        assertEquals("INVALID_REWARD_TIME",assertThrows(EventException.class,
                ()->terms.materialize(REWARD_100,EVENT,EVENT.minusSeconds(1))).code());
        assertEquals("INVALID_REWARD_TIME",assertThrows(EventException.class,
                ()->terms.materialize(REWARD_100,EVENT.plusNanos(1),RECEIVED)).code());
        var max=Instant.ofEpochSecond(Math.floorDiv(Long.MAX_VALUE,1_000_000L),
                Math.floorMod(Long.MAX_VALUE,1_000_000L)*1000L);
        assertEquals("REWARD_EXPIRY_OVERFLOW",assertThrows(CampaignException.class,
                ()->terms.materialize(REWARD_100,max,max)).code());
    }
}
