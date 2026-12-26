package io.github.valuetodays.points.referral.application;

import io.github.valuetodays.points.domain.OwnerRef;
import io.github.valuetodays.points.referral.domain.*;
import io.github.valuetodays.points.referral.infrastructure.SqliteReferralRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class RegistrationQualificationTest {
    @TempDir Path dir;
    private static final Instant NOW=Instant.parse("2026-01-02T00:00:00.123456Z");
    private static final OwnerRef A=new OwnerRef("user","a"), B=new OwnerRef("user","b"),
            C=new OwnerRef("user","c");
    private Path db() { return dir.resolve("referral.sqlite"); }
    private ReferralRegistrationService registrations() {
        return new ReferralRegistrationService(new SqliteReferralRepository(db()),Clock.fixed(NOW,ZoneOffset.UTC),
                "trusted"::equals);
    }
    private RegistrationQualificationService qualifications() {
        return new RegistrationQualificationService(new SqliteReferralRepository(db()));
    }
    private RegistrationFact fact(String id,OwnerRef owner,OwnerRef inviter,long seconds) {
        return new RegistrationFact(id,owner,"account-"+id,owner.equals(A)?3:2,NOW.minusSeconds(seconds),inviter);
    }
    private RegistrationReceipt confirm(RegistrationFact fact) {
        return registrations().confirm("trusted","msg-"+fact.registrationId(),fact);
    }
    private void error(String code,org.junit.jupiter.api.function.Executable action) {
        assertEquals(code,assertThrows(ReferralException.class,action).code());
    }
    private void sql(String command) throws Exception {
        try(var c=DriverManager.getConnection("jdbc:sqlite:"+db());var s=c.createStatement()) {
            s.execute(command);
        }
    }

    @Test void boundRegistrationProducesTwoOriginalRoleFacts() {
        var a=fact("a",A,null,10);var b=fact("b",B,A,5);
        confirm(a);confirm(b);
        var service=qualifications();
        assertTrue(service.find("b").isEmpty());
        var q=service.qualify("b").orElseThrow();
        assertEquals("b",q.registrationId());
        assertEquals(a,q.inviterFact().beneficiary());
        assertEquals(b,q.inviteeFact().beneficiary());
        assertEquals("referral.registration",q.inviterFact().factDomain());
        assertEquals(q.inviterFact().factDomain(),q.inviteeFact().factDomain());
        assertEquals("INVITER:b",q.inviterFact().factId());
        assertEquals("INVITEE:b",q.inviteeFact().factId());
        assertEquals(b.occurredAt(),q.inviterFact().occurredAt());
        assertEquals(b.occurredAt(),q.inviteeFact().occurredAt());
        assertEquals(q,qualifications().find("b").orElseThrow());
        assertEquals(q,qualifications().qualify("b").orElseThrow());
    }
    @Test void unknownAndTerminalNonBoundFactsNeverQualify() {
        var s=qualifications();
        error("REGISTRATION_NOT_FOUND",()->s.qualify("missing"));
        error("REGISTRATION_NOT_FOUND",()->s.find("missing"));
        error("INVALID_IDENTITY",()->s.qualify(" "));
        confirm(fact("a",A,null,10));
        confirm(fact("b",B,B,10));
        confirm(fact("c",C,A,20));
        for(var id:java.util.List.of("a","b","c")) {
            assertTrue(s.qualify(id).isEmpty());
            assertTrue(qualifications().find(id).isEmpty());
        }
    }
    @Test void waitingRequiresExplicitRelationshipResolutionAndOriginalTime() {
        var b=fact("b",B,A,5);var a=fact("a",A,null,10);
        confirm(b);
        assertTrue(qualifications().qualify("b").isEmpty());
        confirm(a);
        assertTrue(qualifications().qualify("b").isEmpty());
        registrations().resolve("b");
        assertTrue(qualifications().find("b").isEmpty());
        var q=qualifications().qualify("b").orElseThrow();
        assertEquals(b.occurredAt(),q.inviterFact().occurredAt());
        assertEquals(a,q.inviterFact().beneficiary());
        assertEquals(q,qualifications().qualify("b").orElseThrow());
    }
    @Test void lateInvalidInviterDoesNotProducePositiveQualification() {
        confirm(fact("b",B,A,10));
        assertTrue(qualifications().qualify("b").isEmpty());
        confirm(fact("a",A,null,10));
        registrations().resolve("b");
        assertTrue(qualifications().qualify("b").isEmpty());
        assertTrue(qualifications().find("b").isEmpty());
    }
    @Test void separateInviteesAndDirectChainDoNotShareRoleIdentity() {
        var a=fact("a",A,null,20);var b=fact("INVITEE:x",B,A,15);
        var c=fact("x",C,B,10);
        confirm(a);confirm(b);confirm(c);
        var q1=qualifications().qualify(b.registrationId()).orElseThrow();
        var q2=qualifications().qualify(c.registrationId()).orElseThrow();
        assertEquals(a,q1.inviterFact().beneficiary());
        assertEquals(b,q2.inviterFact().beneficiary());
        assertEquals(c,q2.inviteeFact().beneficiary());
        assertEquals(4,java.util.Set.of(q1.inviterFact().factId(),q1.inviteeFact().factId(),
                q2.inviterFact().factId(),q2.inviteeFact().factId()).size());
        var d=fact("d",new OwnerRef("org","b"),A,9);
        confirm(d);
        var q3=qualifications().qualify("d").orElseThrow();
        assertEquals(a,q3.inviterFact().beneficiary());
        assertNotEquals(q1.inviterFact().factId(),q3.inviterFact().factId());
        assertEquals(d,q3.inviteeFact().beneficiary());
    }
    @Test void qualificationWriteFailureRollsBackAndCanRecover() throws Exception {
        confirm(fact("a",A,null,10));confirm(fact("b",B,A,5));
        sql("CREATE TRIGGER fail_qualification BEFORE INSERT ON referral_registration_qualification BEGIN SELECT RAISE(ABORT,'injected'); END");
        error("REFERRAL_STORAGE_FAILURE",()->qualifications().qualify("b"));
        assertTrue(qualifications().find("b").isEmpty());
        assertEquals(RegistrationReceipt.Outcome.BOUND,registrations().registration("b").outcome());
        sql("DROP TRIGGER fail_qualification");
        var q=qualifications().qualify("b").orElseThrow();
        assertEquals(q,qualifications().find("b").orElseThrow());
    }
    @Test void concurrentQualificationConvergesAcrossRepositories() throws Exception {
        confirm(fact("a",A,null,10));confirm(fact("b",B,A,5));
        var s1=qualifications();var s2=qualifications();
        var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var one=pool.submit(()->{gate.await();return s1.qualify("b").orElseThrow();});
            var two=pool.submit(()->{gate.await();return s2.qualify("b").orElseThrow();});
            gate.countDown();
            var q=one.get(20,TimeUnit.SECONDS);
            assertEquals(q,two.get(20,TimeUnit.SECONDS));
            assertEquals(q,qualifications().find("b").orElseThrow());
        }
        try(var c=DriverManager.getConnection("jdbc:sqlite:"+db());var s=c.createStatement();
            var rows=s.executeQuery("SELECT count(*) FROM referral_registration_qualification")) {
            assertTrue(rows.next());
            assertEquals(1,rows.getInt(1));
        }
    }
    @Test void explicitResolutionRacesQualificationWithoutPrematurePositive() throws Exception {
        confirm(fact("b",B,A,5));confirm(fact("a",A,null,10));
        var registration=registrations();var qualification=qualifications();
        var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var one=pool.submit(()->{gate.await();return registration.resolve("b");});
            var two=pool.submit(()->{gate.await();return qualification.qualify("b");});
            gate.countDown();
            assertEquals(RegistrationReceipt.Outcome.BOUND,one.get(20,TimeUnit.SECONDS).outcome());
            var observed=two.get(20,TimeUnit.SECONDS);
            var stable=qualifications().qualify("b").orElseThrow();
            if (observed.isPresent()) {
                assertEquals(stable,observed.orElseThrow());
            }
            assertEquals(stable,qualifications().find("b").orElseThrow());
        }
    }
    @Test void upgradeExistingReferralDatabasePreservesRegistrationAndProof() throws Exception {
        confirm(fact("a",A,null,10));var receipt=confirm(fact("b",B,A,5));
        sql("DROP TABLE referral_registration_qualification");
        assertEquals(receipt,registrations().registration("b"));
        assertTrue(qualifications().find("b").isEmpty());
        assertEquals(receipt.fact(),qualifications().qualify("b").orElseThrow().inviteeFact().beneficiary());
    }
}
