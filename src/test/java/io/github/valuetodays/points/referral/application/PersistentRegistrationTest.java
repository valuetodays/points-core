package io.github.valuetodays.points.referral.application;

import io.github.valuetodays.points.domain.OwnerRef;
import io.github.valuetodays.points.referral.domain.*;
import io.github.valuetodays.points.referral.infrastructure.SqliteReferralRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.*;
import java.util.List;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static io.github.valuetodays.points.referral.domain.RegistrationReceipt.Outcome.*;

class PersistentRegistrationTest {
    @TempDir Path dir;
    private static final Instant NOW=Instant.parse("2026-01-02T00:00:00.123456Z");
    private static final OwnerRef A=new OwnerRef("USER","a"), B=new OwnerRef("USER","b");
    private Path db() { return dir.resolve("referral.sqlite"); }
    private ReferralRegistrationService service() {
        return new ReferralRegistrationService(new SqliteReferralRepository(db()),
                Clock.fixed(NOW,ZoneOffset.UTC),s->s.equals("trusted") || s.equals("other"));
    }
    private RegistrationFact fact(String id,OwnerRef owner,OwnerRef inviter,long seconds) {
        return new RegistrationFact(id,owner,"account-"+id,2,NOW.minusSeconds(seconds),inviter);
    }
    private void error(String code,org.junit.jupiter.api.function.Executable action) {
        assertEquals(code,assertThrows(ReferralException.class,action).code());
    }
    private void sql(String command) throws Exception {
        try (var c=DriverManager.getConnection("jdbc:sqlite:"+db());var s=c.createStatement()) {
            s.execute(command);
        }
    }
    @Test void trustedSourceAndTwoIdempotencyKeys() {
        var s=service(); var a=fact("a",A,null,10); var b=fact("b",B,null,9);
        error("REGISTRATION_FORBIDDEN",()->s.confirm("bad","m",a));
        error("REGISTRATION_NOT_FOUND",()->s.registration("a"));
        var first=s.confirm("trusted","m",a);
        assertEquals(NOW,first.receivedAt());
        assertEquals(first,service().confirm("trusted","m",a));
        assertEquals(first,service().confirm("other","alias",a));
        error("REGISTRATION_FORBIDDEN",()->s.confirm("bad","m",a));
        error("IDEMPOTENCY_CONFLICT",()->s.confirm("trusted","m",b));
        error("IDEMPOTENCY_CONFLICT",()->s.confirm("other","new",fact("a",B,null,10)));
        assertEquals(b,s.confirm("other","m",b).fact());
    }
    @Test void conflictingOriginalFieldsAndInvalidTimeDoNotReserveMessage() {
        var s=service(); var a=fact("a",A,null,10);
        var original=s.confirm("trusted","m",a);
        for (var altered:List.of(
                new RegistrationFact("a",A,"other-account",2,a.occurredAt(),null),
                new RegistrationFact("a",A,a.accountId(),3,a.occurredAt(),null),
                new RegistrationFact("a",A,a.accountId(),2,a.occurredAt().plusNanos(1000),null),
                new RegistrationFact("a",A,a.accountId(),2,a.occurredAt(),B))) {
            error("IDEMPOTENCY_CONFLICT",()->s.confirm("other","alias",altered));
        }
        assertEquals(original,s.confirm("other","alias",a));
        var future=fact("future",B,A,-1);
        error("INVALID_TIME",()->s.confirm("trusted","future",future));
        assertEquals(BOUND,s.confirm("trusted","future",fact("b",B,A,9)).outcome());
    }
    @Test void ownerUniquenessIsCompositeAndCannotRetroBind() {
        var s=service(); var a=fact("a",A,null,10);
        s.confirm("trusted","1",a);
        error("OWNER_ALREADY_REGISTERED",()->s.confirm("trusted","2",fact("new",A,B,9)));
        var different=fact("org",new OwnerRef("ORG","a"),null,9);
        assertEquals(different,s.confirm("trusted","2",different).fact());
        assertEquals(UNINVITED,service().resolve("a").outcome());
    }
    @Test void explicitLateProofSurvivesReopenAndReplay() {
        var s=service(); var b=fact("b",B,A,9); var a=fact("a",A,null,10);
        var waiting=s.confirm("trusted","b",b);
        assertEquals(WAIT_INVITER,waiting.outcome());
        assertEquals(waiting,service().resolve("b"));
        service().confirm("trusted","a",a);
        assertEquals(waiting,service().confirm("trusted","b",b));
        var bound=service().resolve("b");
        assertEquals(BOUND,bound.outcome());
        assertEquals(a,bound.inviterRegistration());
        assertEquals(waiting.receivedAt(),bound.receivedAt());
        assertEquals(bound,service().confirm("other","b2",b));
        assertEquals(bound,service().resolve("b"));
    }
    @Test void invalidInvitationsKeepRegistration() {
        var s=service(); var a=fact("a",A,B,10); var b=fact("b",B,B,10);
        s.confirm("trusted","a",a);
        assertEquals(SELF_INVITE,s.confirm("trusted","b",b).outcome());
        assertEquals(INVITER_NOT_EARLIER,service().resolve("a").outcome());
        assertEquals(b,service().registration("a").inviterRegistration());
        assertEquals(a,service().registration("a").fact());
    }
    @Test void knownEarlierDirectProofDoesNotUseGrandparent() {
        var s=service(); var c=fact("c",new OwnerRef("USER","c"),null,30);
        var a=fact("a",A,c.owner(),20); var b=fact("b",B,A,10);
        s.confirm("trusted","c",c); s.confirm("trusted","a",a);
        assertEquals(a,s.confirm("trusted","b",b).inviterRegistration());
        assertEquals(BOUND,service().registration("b").outcome());
    }
    @Test void rejectedMessageWriteRollsBackNewFactAndAlias() throws Exception {
        var s=service(); var a=fact("a",A,null,10);
        sql("CREATE TRIGGER fail_message BEFORE INSERT ON referral_registration_message BEGIN SELECT RAISE(ABORT,'injected'); END");
        error("REFERRAL_STORAGE_FAILURE",()->s.confirm("trusted","m",a));
        error("REGISTRATION_NOT_FOUND",()->service().registration("a"));
        sql("DROP TRIGGER fail_message");
        var receipt=service().confirm("trusted","m",a);
        sql("CREATE TRIGGER fail_message BEFORE INSERT ON referral_registration_message BEGIN SELECT RAISE(ABORT,'injected'); END");
        error("REFERRAL_STORAGE_FAILURE",()->s.confirm("other","alias",a));
        assertEquals(receipt,service().registration("a"));
        sql("DROP TRIGGER fail_message");
        assertEquals(receipt,service().confirm("other","alias",a));
    }
    @Test void failedProofUpdateDoesNotLoseWaitingFact() throws Exception {
        var s=service(); var a=fact("a",A,null,10); var b=fact("b",B,A,9);
        var waiting=s.confirm("trusted","b",b); s.confirm("trusted","a",a);
        sql("CREATE TRIGGER fail_proof BEFORE UPDATE ON referral_registration BEGIN SELECT RAISE(ABORT,'injected'); END");
        error("REFERRAL_STORAGE_FAILURE",()->s.resolve("b"));
        assertEquals(waiting,service().registration("b"));
        sql("DROP TRIGGER fail_proof");
        assertEquals(BOUND,service().resolve("b").outcome());
    }
    private List<String> race(Callable<String> one,Callable<String> two) throws Exception {
        var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var left=pool.submit(()->{gate.await();return one.call();});
            var right=pool.submit(()->{gate.await();return two.call();});
            gate.countDown();
            return List.of(left.get(20,TimeUnit.SECONDS),right.get(20,TimeUnit.SECONDS));
        }
    }
    private String accept(ReferralRegistrationService s,String message,RegistrationFact f) {
        try { return s.confirm("trusted",message,f).fact().registrationId(); }
        catch (ReferralException ex) { return ex.code(); }
    }
    @Test void concurrentOwnerConflictAndMessageConflict() throws Exception {
        var s1=service();var s2=service();
        var result=race(()->accept(s1,"1",fact("a",A,null,10)),
                ()->accept(s2,"2",fact("b",A,null,10)));
        assertEquals(1,result.stream().filter("OWNER_ALREADY_REGISTERED"::equals).count());
        assertEquals(1,result.stream().filter(r->r.equals("a")||r.equals("b")).count());
        var r2=race(()->accept(s1,"shared",fact("c",B,null,10)),
                ()->accept(s2,"shared",fact("d",new OwnerRef("USER","d"),null,10)));
        assertEquals(1,r2.stream().filter("IDEMPOTENCY_CONFLICT"::equals).count());
    }
    @Test void concurrentAliasesAndExplicitProofConverge() throws Exception {
        var s1=service();var s2=service();var b=fact("b",B,A,9);
        assertEquals(List.of("b","b"),race(()->accept(s1,"1",b),()->accept(s2,"2",b)));
        race(()->s1.resolve("b").outcome().name(),()->accept(s2,"a",fact("a",A,null,10)));
        assertEquals(List.of("BOUND","BOUND"),race(()->s1.resolve("b").outcome().name(),
                ()->s2.resolve("b").outcome().name()));
        assertEquals(NOW,service().registration("b").receivedAt());
    }
}
