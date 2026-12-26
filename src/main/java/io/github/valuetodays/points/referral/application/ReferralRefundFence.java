package io.github.valuetodays.points.referral.application;

import io.github.valuetodays.points.marketing.application.RewardCorrectionRepository;
import io.github.valuetodays.points.marketing.domain.BusinessEvent;
import io.github.valuetodays.points.recharge.application.RechargeMarketingBridge;
import io.github.valuetodays.points.referral.domain.FirstRechargeQualification;
import io.github.valuetodays.points.referral.domain.ReferralException;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import static io.github.valuetodays.points.referral.domain.RegistrationQualification.Role.*;

/**
 * Trusted composition for RechargeRefundService's marketing fence callback.
 * It never reads recharge or referral while the recharge writer is held.
 * All three IDs are determined by the original opaque payment ID, even with no role facts.
 */
public final class ReferralRefundFence implements Consumer<BusinessEvent.FactIdentity> {
    private final RewardCorrectionRepository marketing;

    public ReferralRefundFence(RewardCorrectionRepository marketing) {
        this.marketing=Objects.requireNonNull(marketing);
    }

    /** Original recharge gift followed by both independent invitation first-payment facts. */
    public static List<BusinessEvent.FactIdentity> facts(String paymentId) {
        return List.of(new BusinessEvent.FactIdentity(RechargeMarketingBridge.SCHEMA.factDomain(),paymentId),
                new BusinessEvent.FactIdentity(FirstRechargeQualification.FACT_DOMAIN,
                        FirstRechargeQualification.roleFactId(INVITER,paymentId)),
                new BusinessEvent.FactIdentity(FirstRechargeQualification.FACT_DOMAIN,
                        FirstRechargeQualification.roleFactId(INVITEE,paymentId)));
    }

    @Override public void accept(BusinessEvent.FactIdentity original) {
        if (original==null || !RechargeMarketingBridge.SCHEMA.factDomain().equals(original.domain())) {
            throw new ReferralException("INVALID_REFUND_FENCE_FACT");
        }
        // Each commit is durable and idempotent. Stop on failure; RechargeRefundService
        // preserves the trusted matched refund and allows explicit retry of all three.
        for (var fact:facts(original.factId())) {
            marketing.fenceAndListCampaigns(fact);
        }
    }

    /** Real marketing observations, independent of any historical recharge acknowledgement. */
    public record Status(boolean payment,boolean inviter,boolean invitee) {
        public boolean complete() {
            return payment && inviter && invitee;
        }
    }

    public Status status(String paymentId) {
        var identities=facts(paymentId);
        // Fences are monotonic. These are per-fact observations, not a global transaction snapshot.
        return new Status(marketing.auditFact(identities.get(0)).fenced(),
                marketing.auditFact(identities.get(1)).fenced(),
                marketing.auditFact(identities.get(2)).fenced());
    }
}
