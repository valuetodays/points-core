package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.marketing.domain.*;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RewardPlannerTest {
    private static final Instant T=Instant.parse("2026-12-25T00:00:00Z");
    private static final EventSchema SCHEMA=new EventSchema("payment.confirmed",1,"payments",Map.of(
            "paid",new EventSchema.Field(EventSchema.Kind.INTEGER,true),
            "currency",new EventSchema.Field(EventSchema.Kind.TEXT,true),
            "scale",new EventSchema.Field(EventSchema.Kind.INTEGER,true),
            "first",new EventSchema.Field(EventSchema.Kind.BOOLEAN,true)));
    private static final PaymentFactBinding BINDING=new PaymentFactBinding(SCHEMA,"paid","currency","scale");
    private static final BusinessEvent EVENT=new BusinessEvent(new BusinessEvent.MessageIdentity("pay","message"),
            new BusinessEvent.FactIdentity("payments","fact"),SCHEMA.eventType(),1,T.plusSeconds(10),T.plusSeconds(20),
            "subject","beneficiary","account",Map.of("paid",1234L,"currency","CNY","scale",2L,"first",true));
    private static final EventReceipt RECEIPT=new EventReceipt(EVENT,T.plusSeconds(20));

    private RewardSettings settings(String id,String group,int priority,Instant expiry,Duration duration) {
        return new RewardSettings("gift",new SourceRef("marketing","campaign",id),UsageScope.only(List.of("video")),
                expiry,duration,group,priority);
    }
    private CampaignConfig fixed(long units,RewardSettings settings,List<FrequencyPolicy> frequency,Condition condition) {
        return new CampaignConfig(SCHEMA.eventType(),units,2,T,T.plusSeconds(120),condition==null?null:SCHEMA,
                condition,frequency,null,null,settings);
    }
    private CampaignConfig ratio(long threshold,RewardSettings settings) {
        return new CampaignConfig(SCHEMA.eventType(),null,2,T,T.plusSeconds(120),null,null,List.of(),
                new RewardPolicy.Proportional("CNY",2,2,5,2,threshold,4000L),BINDING,settings);
    }
    private Campaign published(String id,CampaignConfig config) {
        var c=new Campaign(id);
        c.saveDraft(config,0,T);
        c.publish(1,T,"ops","publish");
        return c;
    }
    private QualificationResult qualified(List<Campaign> campaigns) {
        return new QualificationResult(EventReceiptResult.Disposition.RECEIVED,RECEIPT,
                new QualificationEvaluator().evaluate(RECEIPT,SCHEMA,campaigns));
    }
    private List<RewardPlanner.Plan> plan(List<Campaign> campaigns,List<FrequencyParticipation> history) {
        return new RewardPlanner().plan(qualified(campaigns),SCHEMA,campaigns,2,history);
    }
    @Test void independentFixedAndRechargeRewardsHaveExactAttributes() {
        var fixed=published("welcome",fixed(100,settings("welcome",null,0,null,null),List.of(),null));
        var recharge=published("recharge",ratio(1000,settings("recharge",null,0,null,Duration.ofDays(30))));
        var result=plan(List.of(fixed,recharge),List.of());
        assertEquals(List.of("recharge","welcome"),result.stream().map(RewardPlanner.Plan::campaignId).toList());
        var r=result.getFirst();
        assertEquals(EVENT.fact(),r.fact());
        assertEquals("beneficiary",r.beneficiaryId());
        assertEquals("account",r.accountId());
        assertEquals(1,r.revision());
        assertEquals(new Quantity(3085,2),r.item().quantity());
        assertEquals(new SourceRef("marketing","campaign","recharge"),r.item().source());
        assertEquals("gift",r.item().nature());
        assertEquals(UsageScope.only(List.of("video")),r.item().scope());
        assertNull(r.item().validity().requestedStart());
        assertEquals(EVENT.occurredAt().plus(Duration.ofDays(30)),r.item().validity().expiresAt());
        assertEquals(new Quantity(100,2),result.getLast().item().quantity());
        assertEquals(ValidityIntent.IMMEDIATE_PERMANENT,result.getLast().item().validity());
        assertThrows(UnsupportedOperationException.class,()->result.clear());
    }
    @Test void conditionFrequencyAndMinimumExcludeCandidatesBeforeSelection() {
        var once=new FrequencyPolicy(FrequencyPolicy.Period.ONCE,1,"UTC");
        var exhausted=published("exhausted",fixed(200,settings("exhausted","g",100,null,null),List.of(once),null));
        var threshold=published("threshold",ratio(1235,settings("threshold","g",90,null,null)));
        var unqualified=published("unqualified",fixed(300,settings("unqualified","g",80,null,null),List.of(),
                new Condition.Comparison("first",Condition.Operator.EQ,List.of(false))));
        var winner=published("winner",fixed(50,settings("winner","g",1,null,null),List.of(),null));
        var history=new FrequencyParticipation("exhausted","beneficiary",new BusinessEvent.FactIdentity("payments","prior"),
                T.plusSeconds(1),FrequencyParticipation.State.UNKNOWN);
        assertEquals(List.of("winner"),plan(List.of(exhausted,threshold,unqualified,winner),List.of(history))
                .stream().map(RewardPlanner.Plan::campaignId).toList());
    }
    @Test void historicalRevisionAndOriginalQualificationAreUsedAfterEdit() {
        var before=settings("old","group",9,null,Duration.ofDays(30));
        var c=published("a",fixed(100,before,List.of(),null));
        var accepted=qualified(List.of(c));
        c.saveDraft(fixed(900,settings("new",null,0,null,null),List.of(),null),2,T.plusSeconds(25));
        c.publish(3,T.plusSeconds(25),"ops","edit");
        var later=published("later",fixed(1000,settings("later",null,0,null,null),List.of(),null));
        var result=new RewardPlanner().plan(accepted,SCHEMA,List.of(later,c),2,List.of());
        assertEquals(1,result.size());
        assertEquals(1,result.getFirst().revision());
        assertEquals(100,result.getFirst().item().quantity().units());
        assertEquals("old",result.getFirst().item().source().reference());
        assertEquals(EVENT.occurredAt().plus(Duration.ofDays(30)),result.getFirst().item().validity().expiresAt());
    }
    @Test void expiredWinnerDoesNotFallBack() {
        var winner=published("a",fixed(100,settings("a","g",10,RECEIPT.receivedAt(),null),List.of(),null));
        var loser=published("b",fixed(100,settings("b","g",1,null,null),List.of(),null));
        assertEquals("REWARD_EXPIRED",assertThrows(CampaignException.class,()->plan(List.of(winner,loser),List.of())).code());
    }
    @Test void replaysRequireOriginalPlanInsteadOfRecomputing() {
        var c=published("a",fixed(100,settings("a",null,0,null,null),List.of(),null));
        var initial=qualified(List.of(c));
        for (var disposition:List.of(EventReceiptResult.Disposition.MESSAGE_REPLAY,EventReceiptResult.Disposition.FACT_REPLAY)) {
            var replay=new QualificationResult(disposition,initial.receipt(),initial.decisions());
            assertEquals("REWARD_PLAN_REPLAY_REQUIRES_ORIGINAL",assertThrows(EventException.class,
                    ()->new RewardPlanner().plan(replay,SCHEMA,List.of(c),2,List.of())).code());
        }
    }
    @Test void missingSettingsOrMissingHistoryCannotInventReward() {
        var c=published("legacy",fixed(100,null,List.of(),null));
        assertEquals("MISSING_REWARD_SETTINGS",assertThrows(CampaignException.class,()->plan(List.of(c),List.of())).code());
        var a=published("a",fixed(100,settings("a",null,0,null,null),List.of(),null));
        var q=qualified(List.of(a));
        assertEquals("MISSING_REWARD_REVISION",assertThrows(CampaignException.class,
                ()->new RewardPlanner().plan(q,SCHEMA,List.of(),2,List.of())).code());
    }
    @Test void zeroRewardAndAccountScaleMismatch() {
        var zero=published("zero",new CampaignConfig(SCHEMA.eventType(),null,2,T,T.plusSeconds(120),null,null,List.of(),
                new RewardPolicy.Proportional("CNY",2,2,1,1000000,0L,null),BINDING,
                settings("zero",null,0,null,null)));
        assertTrue(plan(List.of(zero),List.of()).isEmpty());
        var c=published("a",fixed(100,settings("a",null,0,null,null),List.of(),null));
        assertEquals("ACCOUNT_SCALE_MISMATCH",assertThrows(CampaignException.class,
                ()->new RewardPlanner().plan(qualified(List.of(c)),SCHEMA,List.of(c),0,List.of())).code());
    }
}
