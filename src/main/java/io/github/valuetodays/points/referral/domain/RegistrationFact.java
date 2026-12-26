package io.github.valuetodays.points.referral.domain;

import io.github.valuetodays.points.domain.OwnerRef;
import java.time.Instant;

/** Original registration success assertion; authentication and deduplication are application concerns. */
public record RegistrationFact(String registrationId,OwnerRef owner,String accountId,int pointScale,
                               Instant occurredAt,OwnerRef inviter) {
    public RegistrationFact {
        if (registrationId==null || registrationId.isBlank() || owner==null
                || accountId==null || accountId.isBlank()) {
            throw new ReferralException("INVALID_IDENTITY");
        }
        if (pointScale<0 || pointScale>18) {
            throw new ReferralException("INVALID_SCALE");
        }
        if (occurredAt==null || occurredAt.getNano()%1000!=0) {
            throw new ReferralException("INVALID_TIME");
        }
    }
}
