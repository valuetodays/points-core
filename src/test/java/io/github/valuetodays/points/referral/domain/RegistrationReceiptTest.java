package io.github.valuetodays.points.referral.domain;

import io.github.valuetodays.points.domain.OwnerRef;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;

class RegistrationReceiptTest {
    static final Instant T=Instant.EPOCH;
    static final OwnerRef A=new OwnerRef("user","a"), B=new OwnerRef("user","b"), C=new OwnerRef("user","c");
    static RegistrationFact fact(String id,OwnerRef owner,OwnerRef inviter,long at) {
        return new RegistrationFact(id,owner,"account:"+owner.type()+":"+owner.id(),2,T.plusSeconds(at),inviter);
    }
    static void error(String code,Runnable action) {
        assertEquals(code,assertThrows(ReferralException.class,action::run).code());
    }

    @Test void immutableUninvitedRegistrationCannotBeBackfilled() {
        var f=fact("b",B,null,10);
        var r=new RegistrationReceipt(f,T.plusSeconds(20),null);
        assertEquals(RegistrationReceipt.Outcome.UNINVITED,r.outcome());
        assertEquals(f,r.fact());
        assertEquals(T.plusSeconds(20),r.receivedAt());
        assertSame(r,r.resolve(fact("a",A,null,1)));
        assertNull(r.inviterRegistration());
    }
    @Test void validDirectRelationFreezesOriginalAccountsAndProof() {
        var a=fact("a",A,null,1);
        var b=fact("b",B,A,10);
        var r=new RegistrationReceipt(b,T.plusSeconds(20),a);
        assertEquals(RegistrationReceipt.Outcome.BOUND,r.outcome());
        assertEquals(a,r.inviterRegistration());
        assertEquals(b,r.fact());
        assertEquals("account:user:a",r.inviterRegistration().accountId());
        assertEquals("account:user:b",r.fact().accountId());
        assertEquals(2,r.fact().pointScale());
        assertSame(r,r.resolve(fact("c",C,null,2)));
    }
    @Test void lateEarlierInviterResolvesOnlyOnceWithoutChangingReceiptTime() {
        var original=new RegistrationReceipt(fact("b",B,A,10),T.plusSeconds(20),null);
        assertEquals(RegistrationReceipt.Outcome.WAIT_INVITER,original.outcome());
        assertSame(original,original.resolve(null));
        var proof=fact("a",A,null,1);
        var resolved=original.resolve(proof);
        assertEquals(RegistrationReceipt.Outcome.BOUND,resolved.outcome());
        assertEquals(original.fact(),resolved.fact());
        assertEquals(original.receivedAt(),resolved.receivedAt());
        assertEquals(proof,resolved.inviterRegistration());
        assertEquals(RegistrationReceipt.Outcome.WAIT_INVITER,original.outcome());
        assertSame(resolved,resolved.resolve(fact("a2",A,null,2)));
    }
    @Test void selfInvitationInvalidButOwnerTypeIsPartOfIdentity() {
        var self=new RegistrationReceipt(fact("b",B,B,10),T.plusSeconds(20),null);
        assertEquals(RegistrationReceipt.Outcome.SELF_INVITE,self.outcome());
        assertSame(self,self.resolve(null));
        var otherType=new OwnerRef("team","b");
        var r=new RegistrationReceipt(fact("b",B,otherType,10),T.plusSeconds(20),
                fact("team-b",otherType,null,5));
        assertEquals(RegistrationReceipt.Outcome.BOUND,r.outcome());
    }
    @Test void inviterMustBeStrictlyEarlierEvenIfProofArrivesLater() {
        var b=fact("b",B,A,10);
        var tied=new RegistrationReceipt(b,T.plusSeconds(20),fact("a",A,null,10));
        assertEquals(RegistrationReceipt.Outcome.INVITER_NOT_EARLIER,tied.outcome());
        var late=new RegistrationReceipt(b,T.plusSeconds(20),null).resolve(fact("a",A,null,11));
        assertEquals(RegistrationReceipt.Outcome.INVITER_NOT_EARLIER,late.outcome());
        assertSame(late,late.resolve(fact("a",A,null,1)));
        assertEquals(b,late.fact());
    }
    @Test void wrongInviterProofAndConflictingRegistrationIdentityRejected() {
        var wait=new RegistrationReceipt(fact("b",B,A,10),T.plusSeconds(20),null);
        error("INVITER_MISMATCH",()->wait.resolve(fact("c",C,null,1)));
        error("REGISTRATION_ID_CONFLICT",()->wait.resolve(fact("b",A,null,1)));
        assertEquals(RegistrationReceipt.Outcome.WAIT_INVITER,wait.outcome());
    }
    @Test void directChainNeverMakesGrandparentInviter() {
        var a=fact("a",A,null,1);
        var b=fact("b",B,A,10);
        var c=fact("c",C,B,20);
        assertEquals(RegistrationReceipt.Outcome.BOUND,new RegistrationReceipt(b,T.plusSeconds(12),a).outcome());
        var direct=new RegistrationReceipt(c,T.plusSeconds(21),b);
        assertEquals(B,direct.inviterRegistration().owner());
        assertEquals(RegistrationReceipt.Outcome.BOUND,direct.outcome());
        var loop=new RegistrationReceipt(fact("a",A,B,1),T.plusSeconds(22),b);
        assertEquals(RegistrationReceipt.Outcome.INVITER_NOT_EARLIER,loop.outcome());
    }
    @Test void microsecondOccurrenceOrderingAndOriginalProofAreExact() {
        var a=new RegistrationFact("a",A,"a",2,T.plusNanos(1000),null);
        var b=new RegistrationFact("b",B,"b",2,T.plusNanos(2000),A);
        var received=T.plusNanos(3000);
        var wait=new RegistrationReceipt(b,received,null);
        var bound=wait.resolve(a);
        assertEquals(RegistrationReceipt.Outcome.BOUND,bound.outcome());
        assertEquals(received,bound.receivedAt());
        assertEquals(T.plusNanos(1000),bound.inviterRegistration().occurredAt());
        assertEquals(RegistrationReceipt.Outcome.INVITER_NOT_EARLIER,
                wait.resolve(new RegistrationFact("a",A,"a",2,b.occurredAt(),null)).outcome());
        error("INVITER_MISMATCH",()->new RegistrationReceipt(fact("b",B,null,10),T.plusSeconds(20),a));
        error("INVITER_MISMATCH",()->new RegistrationReceipt(fact("b",B,B,10),T.plusSeconds(20),fact("b2",B,null,1)));
    }
    @Test void registrationFieldsAndReceiptTimeValidated() {
        error("INVALID_IDENTITY",()->new RegistrationFact("",A,"a",2,T,null));
        error("INVALID_IDENTITY",()->new RegistrationFact("a",null,"a",2,T,null));
        error("INVALID_IDENTITY",()->new RegistrationFact("a",A," ",2,T,null));
        error("INVALID_SCALE",()->new RegistrationFact("a",A,"a",-1,T,null));
        error("INVALID_SCALE",()->new RegistrationFact("a",A,"a",19,T,null));
        error("INVALID_TIME",()->new RegistrationFact("a",A,"a",2,T.plusNanos(1),null));
        error("INVALID_TIME",()->new RegistrationReceipt(fact("a",A,null,10),T.plusSeconds(9),null));
        error("INVALID_TIME",()->new RegistrationReceipt(fact("a",A,null,10),T.plusSeconds(10).plusNanos(1),null));
        var precise=new RegistrationReceipt(new RegistrationFact("a",A,"a",18,T.plusNanos(1000),null),
                T.plusNanos(2000),null);
        assertEquals(RegistrationReceipt.Outcome.UNINVITED,precise.outcome());
    }
}
