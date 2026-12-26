package io.github.valuetodays.points.referral.domain;

import java.time.Instant;

/** Positive original registration trigger, independent of account verification and reward fulfillment. */
public record RegistrationQualification(RegistrationFact invitee,RegistrationFact inviter) {
    public static final String FACT_DOMAIN="referral.registration";
    public enum Role { INVITER, INVITEE }

    public RegistrationQualification {
        if (invitee==null || inviter==null || !inviter.owner().equals(invitee.inviter())
                || invitee.owner().equals(inviter.owner())
                || invitee.registrationId().equals(inviter.registrationId())
                || !inviter.occurredAt().isBefore(invitee.occurredAt())) {
            throw new ReferralException("REGISTRATION_NOT_QUALIFIED");
        }
    }

    public String registrationId() {
        return invitee.registrationId();
    }
    public RoleFact inviterFact() {
        return new RoleFact(Role.INVITER,registrationId(),inviter,invitee.occurredAt());
    }
    public RoleFact inviteeFact() {
        return new RoleFact(Role.INVITEE,registrationId(),invitee,invitee.occurredAt());
    }

    /** Stable identity within the registration fact domain; original id is opaque, not normalized. */
    public record RoleFact(Role role,String registrationId,RegistrationFact beneficiary,Instant occurredAt) {
        public String factDomain() {
            return FACT_DOMAIN;
        }
        public String factId() {
            return role.name()+":"+registrationId;
        }
    }
}
