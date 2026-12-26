package io.github.valuetodays.points.referral.domain;

import io.github.valuetodays.points.domain.OwnerRef;
import io.github.valuetodays.points.recharge.domain.PaymentFact;
import java.time.Instant;

/** Original accepted first payment and immutable direct relationship; not a reward or authorization. */
public record FirstRechargeQualification(PaymentFact payment,OwnerRef paymentOwner,RegistrationQualification relation) {
    public static final String FACT_DOMAIN="referral.first-recharge";

    public FirstRechargeQualification {
        if (payment==null || relation==null || !relation.invitee().owner().equals(paymentOwner)
                || payment.occurredAt().isBefore(relation.invitee().occurredAt())) {
            throw new ReferralException("FIRST_RECHARGE_NOT_QUALIFIED");
        }
    }
    /** The identity is available even before the payment or relationship is received. */
    public static String roleFactId(RegistrationQualification.Role role,String paymentId) {
        if (role==null || paymentId==null || paymentId.isBlank()) {
            throw new ReferralException("INVALID_IDENTITY");
        }
        return role.name()+":"+paymentId;
    }

    public RoleFact inviterFact() {
        return new RoleFact(RegistrationQualification.Role.INVITER,payment,relation.inviter());
    }
    public RoleFact inviteeFact() {
        return new RoleFact(RegistrationQualification.Role.INVITEE,payment,relation.invitee());
    }
    public record RoleFact(RegistrationQualification.Role role,PaymentFact payment,RegistrationFact beneficiary) {
        public String factDomain() { return FACT_DOMAIN; }
        public String factId() { return roleFactId(role,payment.paymentId()); }
        public Instant occurredAt() { return payment.occurredAt(); }
    }
}
