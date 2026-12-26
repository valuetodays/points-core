package io.github.valuetodays.points.referral.domain;

import java.time.Instant;

/** Original registration and optional original inviter proof; no mutable relationship or reward state. */
public record RegistrationReceipt(RegistrationFact fact,Instant receivedAt,RegistrationFact inviterRegistration) {
    public enum Outcome { UNINVITED, WAIT_INVITER, BOUND, SELF_INVITE, INVITER_NOT_EARLIER }

    public RegistrationReceipt {
        if (fact==null) {
            throw new ReferralException("INVALID_IDENTITY");
        }
        if (receivedAt==null || receivedAt.getNano()%1000!=0 || receivedAt.isBefore(fact.occurredAt())) {
            throw new ReferralException("INVALID_TIME");
        }
        if (inviterRegistration!=null) {
            if (fact.inviter()==null || fact.owner().equals(fact.inviter())
                    || !fact.inviter().equals(inviterRegistration.owner())) {
                throw new ReferralException("INVITER_MISMATCH");
            }
            if (fact.registrationId().equals(inviterRegistration.registrationId())) {
                throw new ReferralException("REGISTRATION_ID_CONFLICT");
            }
        }
    }

    public Outcome outcome() {
        if (fact.inviter()==null) {
            return Outcome.UNINVITED;
        }
        if (fact.owner().equals(fact.inviter())) {
            return Outcome.SELF_INVITE;
        }
        if (inviterRegistration==null) {
            return Outcome.WAIT_INVITER;
        }
        return inviterRegistration.occurredAt().isBefore(fact.occurredAt())
                ?Outcome.BOUND:Outcome.INVITER_NOT_EARLIER;
    }

    /** Resolve only a pending original invitation; terminal observations cannot be rebound or reclassified. */
    public RegistrationReceipt resolve(RegistrationFact knownInviter) {
        if (outcome()!=Outcome.WAIT_INVITER || knownInviter==null) {
            return this;
        }
        return new RegistrationReceipt(fact,receivedAt,knownInviter);
    }
}
