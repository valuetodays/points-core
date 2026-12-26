package io.github.valuetodays.points.recharge.application;

import io.github.valuetodays.points.domain.OwnerRef;
import io.github.valuetodays.points.marketing.application.EventSourceAuthorization;
import io.github.valuetodays.points.marketing.application.PersistentRewardIntake;
import io.github.valuetodays.points.marketing.application.RewardIntakeResult;
import io.github.valuetodays.points.marketing.domain.EventSchema;
import io.github.valuetodays.points.marketing.domain.EventSubmission;
import io.github.valuetodays.points.marketing.domain.PaymentFactBinding;
import io.github.valuetodays.points.recharge.domain.PaymentReceipt;
import io.github.valuetodays.points.recharge.domain.RechargeException;
import java.util.Map;
import java.util.Objects;

/** Internal, replayable bridge from an accepted recharge fact to the existing marketing protocol. */
public final class RechargeMarketingBridge {
    public static final String SOURCE="recharge";
    public static final EventSchema SCHEMA=new EventSchema("payment.confirmed",1,"payments",Map.of(
            "paid",new EventSchema.Field(EventSchema.Kind.INTEGER,true),
            "currency",new EventSchema.Field(EventSchema.Kind.TEXT,true),
            "scale",new EventSchema.Field(EventSchema.Kind.INTEGER,true),
            "first",new EventSchema.Field(EventSchema.Kind.BOOLEAN,true)));
    public static final PaymentFactBinding BINDING=new PaymentFactBinding(SCHEMA,"paid","currency","scale");

    private record Envelope(EventSubmission submission,int accountScale) {}
    private final RechargeRepository recharge;
    private final PersistentRewardIntake marketing;

    public RechargeMarketingBridge(RechargeRepository recharge,PersistentRewardIntake marketing) {
        this.recharge=Objects.requireNonNull(recharge);
        this.marketing=Objects.requireNonNull(marketing);
    }

    public RewardIntakeResult receive(String paymentId) {
        var event=event(recharge,paymentId);
        // No recharge transaction spans marketing receipt or core fulfillment.
        return marketing.receive(SOURCE,event.submission(),event.accountScale());
    }

    /** Compose at the trusted marketing boundary, never authorize based on client labels alone. */
    public static EventSourceAuthorization authorization(RechargeRepository recharge) {
        Objects.requireNonNull(recharge);
        return (source,submission) -> {
            if (!SOURCE.equals(source) || submission==null) {
                return false;
            }
            try {
                return event(recharge,submission.factId()).submission().equals(submission);
            } catch (RechargeException ex) {
                return false;
            }
        };
    }

    private static Envelope event(RechargeRepository recharge,String paymentId) {
        if (paymentId==null || paymentId.isBlank()) {
            throw new RechargeException("INVALID_IDENTITY");
        }
        return recharge.read(tx -> {
            var receipt=tx.paymentById(paymentId).orElseThrow(() -> new RechargeException("PAYMENT_NOT_FOUND"));
            if (receipt.outcome()!=PaymentReceipt.Outcome.ACCEPTED) {
                throw new RechargeException("PAYMENT_NOT_ACCEPTED");
            }
            if (tx.hasMatchedRefund(paymentId)) {
                throw new RechargeException("PAYMENT_REFUNDED");
            }
            var fact=receipt.fact();
            var order=tx.orderById(fact.orderId()).orElseThrow(() -> new RechargeException("ORDER_NOT_FOUND"));
            var amount=fact.amount();
            var submission=new EventSubmission("recharge:v1:"+paymentId,SCHEMA.factDomain(),paymentId,
                    SCHEMA.eventType(),SCHEMA.version(),fact.occurredAt(),order.id(),
                    beneficiaryKey(order.beneficiary()),order.accountId(),
                    Map.of("paid",amount.units(),"currency",amount.currency(),"scale",(long)amount.scale(),"first",receipt.first()));
            return new Envelope(submission,order.points().scale());
        });
    }

    /** Marketing beneficiary IDs are opaque; preserve both owner components without collisions. */
    private static String beneficiaryKey(OwnerRef owner) {
        return owner.type().length()+":"+owner.type()+owner.id().length()+":"+owner.id();
    }
}
