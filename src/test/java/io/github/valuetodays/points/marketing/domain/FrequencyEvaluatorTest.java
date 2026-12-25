package io.github.valuetodays.points.marketing.domain;

import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.valuetodays.points.marketing.domain.FrequencyPolicy.Period.*;
import static io.github.valuetodays.points.marketing.domain.FrequencyParticipation.State.*;

class FrequencyEvaluatorTest {
    private static final Instant T=Instant.parse("2026-12-25T00:00:00Z");
    private final FrequencyEvaluator evaluator=new FrequencyEvaluator();
    private static BusinessEvent event(Instant at,String account) {
        return new BusinessEvent(new BusinessEvent.MessageIdentity("source","m"),
                new BusinessEvent.FactIdentity("domain","candidate"),"login.completed",1,at,at,
                "subject","beneficiary",account,Map.of());
    }
    private static FrequencyParticipation entry(String campaign,String beneficiary,String id,Instant at,FrequencyParticipation.State state) {
        return new FrequencyParticipation(campaign,beneficiary,new BusinessEvent.FactIdentity("domain",id),at,state);
    }
    private static FrequencyParticipation entry(String id,String at,FrequencyParticipation.State state) {
        return entry("a","beneficiary",id,Instant.parse(at),state);
    }
    private FrequencyAssessment assess(FrequencyPolicy policy,Instant at,FrequencyParticipation... entries) {
        return evaluator.assess("a",event(at,"new-account"),policy,List.of(entries));
    }

    @Test void onceCountsByCampaignAndBeneficiaryNotNewAccountOrDate() {
        var policy=new FrequencyPolicy(ONCE,1,null);
        var history=List.of(entry("a","beneficiary","old",T.minusSeconds(90_000),SUCCEEDED),
                entry("b","beneficiary","other-campaign",T,SUCCEEDED),
                entry("a","different","other-user",T,SUCCEEDED));
        var original=evaluator.assess("a",event(T,"old-account"),policy,history);
        var changed=evaluator.assess("a",event(T,"new-account"),policy,history);
        assertEquals(original,changed);
        assertEquals(1,changed.used());
        assertFalse(changed.available());
        assertEquals(0,changed.remaining());
        assertTrue(changed.bucketStart().isEmpty());
    }

    @Test void campaignLifetimeCountsOnlyOccupiedOrSuccessfulHistoryAcrossDates() {
        var result=assess(new FrequencyPolicy(CAMPAIGN,3,"UTC"),T,
                entry("one","2025-01-01T00:00:00Z",PENDING),
                entry("two","2026-01-01T00:00:00Z",UNKNOWN),
                entry("three","2026-12-25T00:00:00Z",SUCCEEDED),
                entry("failed","2026-12-25T00:00:00Z",FAILED_FINAL));
        assertEquals(3,result.used());
        assertEquals(0,result.remaining());
        assertFalse(result.available());
        assertTrue(result.bucketStart().isEmpty());
    }

    @Test void loweringLimitDoesNotResetHistoryOrMakeRemainingNegative() {
        var history=List.of(entry("a","beneficiary","one",T,PENDING),entry("a","beneficiary","two",T,SUCCEEDED));
        var reduced=evaluator.assess("a",event(T,"account"),new FrequencyPolicy(CAMPAIGN,1,"UTC"),history);
        assertEquals(2,reduced.used());
        assertEquals(0,reduced.remaining());
        assertFalse(reduced.available());
        var raised=evaluator.assess("a",event(T,"account"),new FrequencyPolicy(CAMPAIGN,3,"UTC"),history);
        assertEquals(2,raised.used());
        assertEquals(1,raised.remaining());
        assertTrue(raised.available());
    }

    @Test void naturalDayUsesActivityZoneAndCountsAlreadyAcceptedLaterEventInSameDay() {
        var at=Instant.parse("2026-12-25T16:00:00Z");
        var before=entry("before","2026-12-25T15:59:59.999999Z",PENDING);
        var later=entry("later","2026-12-25T16:01:00Z",UNKNOWN);
        var utc=assess(new FrequencyPolicy(DAY,2,"UTC"),at,before,later);
        var china=assess(new FrequencyPolicy(DAY,2,"Asia/Shanghai"),at,before,later);
        assertEquals(LocalDate.parse("2026-12-25"),utc.bucketStart().orElseThrow());
        assertEquals(2,utc.used());
        assertEquals(LocalDate.parse("2026-12-26"),china.bucketStart().orElseThrow());
        assertEquals(1,china.used());
        assertTrue(china.available());
    }

    @Test void dstSpringAndAutumnUseCalendarNotFixed24Hours() {
        var p=new FrequencyPolicy(DAY,2,"America/New_York");
        var spring=assess(p,Instant.parse("2026-03-09T03:59:59Z"),
                entry("start","2026-03-08T05:00:00Z",SUCCEEDED),
                entry("next","2026-03-09T04:00:00Z",PENDING));
        assertEquals(LocalDate.parse("2026-03-08"),spring.bucketStart().orElseThrow());
        assertEquals(1,spring.used());
        var autumn=assess(p,Instant.parse("2026-11-02T04:59:59Z"),
                entry("first-0130","2026-11-01T05:30:00Z",SUCCEEDED),
                entry("second-0130","2026-11-01T06:30:00Z",UNKNOWN),
                entry("next","2026-11-02T05:00:00Z",PENDING));
        assertEquals(LocalDate.parse("2026-11-01"),autumn.bucketStart().orElseThrow());
        assertEquals(2,autumn.used());
        assertFalse(autumn.available());
    }

    @Test void mondayWeekBoundaryAcrossYearAndNaturalMonthLeapYear() {
        var week=assess(new FrequencyPolicy(WEEK,2,"UTC"),Instant.parse("2027-01-01T00:00:00Z"),
                entry("sunday","2026-12-27T23:59:59Z",SUCCEEDED),
                entry("monday","2026-12-28T00:00:00Z",SUCCEEDED),
                entry("next","2027-01-04T00:00:00Z",PENDING));
        assertEquals(LocalDate.parse("2026-12-28"),week.bucketStart().orElseThrow());
        assertEquals(1,week.used());
        var month=assess(new FrequencyPolicy(MONTH,2,"UTC"),Instant.parse("2028-02-29T23:59:59.999999Z"),
                entry("jan","2028-01-31T23:59:59.999999Z",SUCCEEDED),
                entry("feb","2028-02-01T00:00:00Z",SUCCEEDED),
                entry("march","2028-03-01T00:00:00Z",PENDING));
        assertEquals(LocalDate.parse("2028-02-01"),month.bucketStart().orElseThrow());
        assertEquals(1,month.used());
    }

    @Test void emptyHistoryAndMaximumLongAreExact() {
        var policy=new FrequencyPolicy(CAMPAIGN,Long.MAX_VALUE,null);
        var empty=assess(policy,T);
        assertEquals(Long.MAX_VALUE,empty.remaining());
        assertTrue(empty.available());
        var one=assess(policy,T,entry("a","beneficiary","old",T,PENDING));
        assertEquals(Long.MAX_VALUE-1,one.remaining());
        assertEquals("UTC",policy.zoneId());
    }

    @Test void rejectsInvalidFrequencyConfiguration() {
        for (var invalid:List.<Runnable>of(
                ()->new FrequencyPolicy(null,1,"UTC"),
                ()->new FrequencyPolicy(ONCE,2,"UTC"),
                ()->new FrequencyPolicy(DAY,0,"UTC"),
                ()->new FrequencyPolicy(WEEK,-1,"UTC"),
                ()->new FrequencyPolicy(MONTH,1,"+08:00"),
                ()->new FrequencyPolicy(DAY,1,"PST"),
                ()->new FrequencyPolicy(DAY,1,""))) {
            assertEquals("INVALID_FREQUENCY_POLICY",assertThrows(CampaignException.class,invalid::run).code());
        }
    }

    @Test void rejectsInvalidEventTimeEvenForLifetime() {
        var p=new FrequencyPolicy(CAMPAIGN,1,"UTC");
        for (Instant invalid:List.of(T.plusNanos(1),Instant.MAX)) {
            assertEquals("INVALID_FREQUENCY_TIME",assertThrows(EventException.class,()->assess(p,invalid)).code());
        }
        assertEquals("INVALID_FREQUENCY_TIME",assertThrows(EventException.class,()->p.bucketStart(null)).code());
    }

    @Test void duplicateHistoryAndAlreadyRecordedCandidateCannotBeReassessed() {
        var p=new FrequencyPolicy(DAY,10,"UTC");
        var old=entry("a","beneficiary","old",T,PENDING);
        assertEquals("DUPLICATE_FREQUENCY_FACT",assertThrows(EventException.class,()->assess(p,T,old,old)).code());
        var self=entry("a","beneficiary","candidate",T,FAILED_FINAL);
        assertEquals("FREQUENCY_FACT_ALREADY_RECORDED",assertThrows(EventException.class,()->assess(p,T,self)).code());
        var otherDomain=new FrequencyParticipation("a","beneficiary",new BusinessEvent.FactIdentity("other","old"),T,UNKNOWN);
        assertEquals(2,assess(p,T,old,otherDomain).used());
    }

    @Test void rejectMalformedParticipationOrCandidateAndHistory() {
        assertEquals("INVALID_FREQUENCY_ENTRY",assertThrows(EventException.class,()->entry("","beneficiary","id",T,PENDING)).code());
        assertEquals("INVALID_FREQUENCY_ENTRY",assertThrows(EventException.class,()->entry("a","beneficiary","id",T,null)).code());
        var p=new FrequencyPolicy(DAY,1,"UTC");
        assertEquals("INVALID_FREQUENCY_CANDIDATE",assertThrows(EventException.class,()->evaluator.assess("",event(T,"a"),p,List.of())).code());
        assertEquals("INVALID_FREQUENCY_HISTORY",assertThrows(EventException.class,()->evaluator.assess("a",event(T,"a"),p,null)).code());
    }
}
