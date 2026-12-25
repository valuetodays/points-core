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

class SqliteEventReceiptRepositoryTest {
    @TempDir Path temp;
    private static final Instant AT = Instant.parse("2026-12-25T00:00:00.123456Z");
    private static final Instant FIRST = AT.plusSeconds(1);
    private static final Instant LATER = FIRST.plusSeconds(60);
    private static final Map<String,Object> ATTRS = Map.of("units", 9007199254740993L, "currency", "CNY", "first", true);
    private static final Map<String,EventSchema.Field> FIELDS = Map.of(
            "units", new EventSchema.Field(EventSchema.Kind.INTEGER,true),
            "currency", new EventSchema.Field(EventSchema.Kind.TEXT,true),
            "first", new EventSchema.Field(EventSchema.Kind.BOOLEAN,false));

    private Path db() { return temp.resolve("marketing.db"); }

    private PersistentEventIntake intake(Instant at) {
        var clock = Clock.fixed(at, ZoneOffset.UTC);
        return new PersistentEventIntake(new BusinessEventValidator((s,e) -> !s.equals("untrusted") && e.accountId().equals("account"),
                clock, List.of(new EventSchema("payment.confirmed",1,"payments",FIELDS),
                        new EventSchema("payment.confirmed",2,"payments",FIELDS),
                        new EventSchema("other.confirmed",1,"other",FIELDS))),
                new SqliteEventReceiptRepository(db(),clock));
    }

    private static EventSubmission event(String message, String fact, Map<String,Object> attrs) {
        return new EventSubmission(message,"payments",fact,"payment.confirmed",1,AT,"subject","beneficiary","account",attrs);
    }

    private static void error(String code, Runnable operation) {
        assertEquals(code, assertThrows(EventException.class,operation::run).code());
    }

    @Test void reopensAndReturnsOriginalReceiptEvenWhenClockAndMapOrderChange() {
        var first = intake(FIRST).receive("service",event("m","f",ATTRS));
        var reordered = new LinkedHashMap<String,Object>();
        reordered.put("first",true); reordered.put("currency","CNY"); reordered.put("units",9007199254740993L);
        var replay = intake(LATER).receive("service",event("m","f",reordered));
        assertEquals(RECEIVED,first.disposition());
        assertEquals(MESSAGE_REPLAY,replay.disposition());
        assertEquals(first.receipt(),replay.receipt());
        assertEquals(FIRST,first.receipt().receivedAt());
        assertEquals(FIRST,first.receipt().event().validatedAt());
        assertEquals(ATTRS,replay.receipt().event().attributes());
    }

    @Test void aliasesAreDurablyRecordedAcrossSourcesAndDoNotChangeOriginal() {
        var original = intake(FIRST).receive("source-a",event("m","f",ATTRS));
        var alias = intake(LATER).receive("source-b",event("m","f",ATTRS));
        assertEquals(FACT_REPLAY,alias.disposition());
        assertEquals(original.receipt(),alias.receipt());
        var again = intake(LATER).receive("source-b",event("m","f",ATTRS));
        assertEquals(MESSAGE_REPLAY,again.disposition());
        assertEquals(original.receipt(),again.receipt());
    }

    @Test void reusedMessageForDifferentFactIsConflictAndCannotPoisonNewFact() {
        intake(FIRST).receive("source",event("m","f",ATTRS));
        error("MESSAGE_CONFLICT",() -> intake(LATER).receive("source",event("m","new",ATTRS)));
        assertEquals(RECEIVED,intake(LATER).receive("source",event("m2","new",ATTRS)).disposition());
    }

    @Test void sameFactChangedContentRejectedWithoutConsumingNewMessageIdentity() {
        var first = intake(FIRST).receive("source",event("m","f",ATTRS));
        var changed = Map.<String,Object>of("currency","CNY","units",1L);
        error("FACT_CONFLICT",() -> intake(LATER).receive("source",event("m2","f",changed)));
        assertEquals(FACT_REPLAY,intake(LATER).receive("source",event("m2","f",ATTRS)).disposition());
        assertEquals(first.receipt(),intake(LATER).receive("source",event("m","f",ATTRS)).receipt());
    }

    @Test void sameMessageChangedContentAndAliasChangedFactAreMessageConflicts() {
        intake(FIRST).receive("source",event("m","f",ATTRS));
        intake(LATER).receive("source",event("alias","f",ATTRS));
        error("MESSAGE_CONFLICT",() -> intake(LATER).receive("source",event("m","f",Map.of("currency","CNY","units",0L))));
        error("MESSAGE_CONFLICT",() -> intake(LATER).receive("source",event("alias","other",ATTRS)));
    }

    @Test void versionOccurrenceAndBeneficiaryAreFactContentNotNewIdentity() {
        intake(FIRST).receive("source",event("m","f",ATTRS));
        error("FACT_CONFLICT",() -> intake(LATER).receive("source",new EventSubmission("m2","payments","f","payment.confirmed",2,AT,"subject","beneficiary","account",ATTRS)));
        error("FACT_CONFLICT",() -> intake(LATER).receive("source",new EventSubmission("m2","payments","f","payment.confirmed",1,AT.minusSeconds(1),"subject","beneficiary","account",ATTRS)));
        error("FACT_CONFLICT",() -> intake(LATER).receive("source",new EventSubmission("m2","payments","f","payment.confirmed",1,AT,"subject","different","account",ATTRS)));
    }

    @Test void namespaceSeparatesFactsAndMessagesWithoutDelimiterCollision() {
        assertEquals(RECEIVED,intake(FIRST).receive("a:b",event("c","f",ATTRS)).disposition());
        assertEquals(RECEIVED,intake(FIRST).receive("a",event("b:c","g",ATTRS)).disposition());
        assertEquals(RECEIVED,intake(FIRST).receive("a",new EventSubmission("m","other","f","other.confirmed",1,AT,"subject","beneficiary","account",ATTRS)).disposition());
    }

    @Test void rejectsUntrustedReplayBeforeRepositoryEvenWhenFactExists() {
        intake(FIRST).receive("source",event("m","f",ATTRS));
        error("UNTRUSTED_EVENT",() -> intake(LATER).receive("untrusted",event("m","f",ATTRS)));
        error("UNTRUSTED_EVENT",() -> intake(LATER).receive("source",new EventSubmission("m","payments","f","payment.confirmed",1,AT,"subject","beneficiary","wrong",ATTRS)));
    }

    @Test void parallelIndependentConnectionsReceiveOneFactAndRememberEveryAlias() throws Exception {
        int count = 8;
        var services = new ArrayList<PersistentEventIntake>();
        for (int i=0;i<count;i++) {
            services.add(intake(FIRST));
        }
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(count)) {
            var futures = new ArrayList<Future<EventReceiptResult>>();
            for (int i=0;i<count;i++) {
                int n=i;
                futures.add(pool.submit(() -> {start.await(); return services.get(n).receive("source",event("m"+n,"f",ATTRS));}));
            }
            start.countDown();
            var results = new ArrayList<EventReceiptResult>();
            for (var future : futures) {
                results.add(future.get(20,TimeUnit.SECONDS));
            }
            assertEquals(1,results.stream().filter(r -> r.disposition()==RECEIVED).count());
            assertEquals(count-1,results.stream().filter(r -> r.disposition()==FACT_REPLAY).count());
            assertTrue(results.stream().allMatch(r -> r.receipt().equals(results.getFirst().receipt())));
            for (int i=0;i<count;i++) {
                assertEquals(MESSAGE_REPLAY,intake(LATER).receive("source",event("m"+i,"f",ATTRS)).disposition());
            }
        }
    }

    @Test void aliasInsertFailureRollsBackFactAttributesAndMessage() throws Exception {
        var service = intake(FIRST);
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db()); var s=c.createStatement()) {
            s.execute("CREATE TRIGGER fail_message BEFORE INSERT ON marketing_event_message BEGIN SELECT RAISE(ABORT,'injected'); END");
        }
        error("EVENT_STORAGE_FAILURE",() -> service.receive("source",event("m","f",ATTRS)));
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db()); var s=c.createStatement()) {
            for (String table:List.of("marketing_event_fact","marketing_event_attribute","marketing_event_message")) {
                try (var rows=s.executeQuery("SELECT count(*) FROM "+table)) {
                    assertTrue(rows.next()); assertEquals(0,rows.getInt(1));
                }
            }
            s.execute("DROP TRIGGER fail_message");
        }
        assertEquals(RECEIVED,intake(LATER).receive("source",event("m","f",ATTRS)).disposition());
    }

    @Test void validationTimeIsNotFirstReceiptTimeAndClockRegressionRejected() {
        var validator = new BusinessEventValidator((s,e) -> true,Clock.fixed(FIRST,ZoneOffset.UTC),
                List.of(new EventSchema("payment.confirmed",1,"payments",FIELDS)));
        var accepted = new PersistentEventIntake(validator,new SqliteEventReceiptRepository(db(),Clock.fixed(LATER,ZoneOffset.UTC)))
                .receive("source",event("m","f",ATTRS));
        assertEquals(FIRST,accepted.receipt().event().validatedAt());
        assertEquals(LATER,accepted.receipt().receivedAt());
        var regressed = new PersistentEventIntake(validator,new SqliteEventReceiptRepository(db(),Clock.fixed(AT.minusSeconds(1),ZoneOffset.UTC)));
        error("INVALID_RECEIPT_TIME",() -> regressed.receive("source",event("new","new",ATTRS)));
        assertEquals(RECEIVED,intake(LATER).receive("source",event("new","new",ATTRS)).disposition());
    }
}
