package io.github.valuetodays.points.referral.application;

import io.github.valuetodays.points.domain.OwnerRef;
import io.github.valuetodays.points.recharge.application.RechargeRepository;
import io.github.valuetodays.points.recharge.domain.PaymentReceipt;
import io.github.valuetodays.points.referral.domain.*;
import java.util.Objects;
import java.util.Optional;
import static io.github.valuetodays.points.referral.domain.FirstRechargeObservation.Outcome.*;

/** Reads the authoritative recharge receipt by id; never accepts caller-provided payment or owner assertions. */
public final class FirstRechargeQualificationService {
    private final RegistrationRepository referral;
    private final RechargeRepository recharge;

    public FirstRechargeQualificationService(RegistrationRepository referral,RechargeRepository recharge) {
        this.referral=Objects.requireNonNull(referral);
        this.recharge=Objects.requireNonNull(recharge);
    }
    public record Result(FirstRechargeObservation.Outcome outcome,FirstRechargeQualification qualification) {}
    private record Payment(PaymentReceipt receipt,OwnerRef owner,boolean refunded) {}

    public Result qualify(String paymentId) {
        var payment=payment(paymentId);
        if (payment.receipt().outcome()!=PaymentReceipt.Outcome.ACCEPTED) {
            return new Result(NOT_ACCEPTED,null);
        }
        if (!payment.receipt().first()) {
            return new Result(NOT_FIRST,null);
        }
        if (payment.refunded()) {
            return new Result(REFUNDED,null);
        }
        // The recharge snapshot is closed before the referral transaction; no cross-DB atomic promise.
        return referral.write(tx->{
            var old=tx.firstRechargeObservation(paymentId);
            if (old!=null && !old.pending()) {
                return result(tx,old,payment);
            }
            var receipt=tx.byOwner(payment.owner());
            var current=observe(paymentId,payment,receipt);
            if (!current.equals(old)) {
                tx.saveFirstRechargeObservation(current);
            }
            return result(tx,current,payment);
        });
    }

    /** Historical observation, even after refund. Does not create/refresh a qualification or authorize marketing. */
    public Optional<Result> find(String paymentId) {
        var payment=payment(paymentId);
        return referral.read(tx->Optional.ofNullable(tx.firstRechargeObservation(paymentId))
                .map(observation->result(tx,observation,payment)));
    }

    private Payment payment(String id) {
        if (id==null || id.isBlank()) {
            throw new ReferralException("INVALID_IDENTITY");
        }
        return recharge.read(tx->{
            var receipt=tx.paymentById(id).orElseThrow(()->new ReferralException("PAYMENT_NOT_FOUND"));
            if (receipt.outcome()!=PaymentReceipt.Outcome.ACCEPTED) {
                return new Payment(receipt,null,false);
            }
            var order=tx.orderById(receipt.fact().orderId())
                    .orElseThrow(()->new ReferralException("RECHARGE_EVIDENCE_MISSING"));
            return new Payment(receipt,order.beneficiary(),tx.hasMatchedRefund(id));
        });
    }
    private static FirstRechargeObservation observe(String id,Payment payment,RegistrationReceipt receipt) {
        if (receipt==null) {
            return new FirstRechargeObservation(id,WAIT_REGISTRATION,null);
        }
        var registrationId=receipt.fact().registrationId();
        if (payment.receipt().fact().occurredAt().isBefore(receipt.fact().occurredAt())) {
            return new FirstRechargeObservation(id,BEFORE_REGISTRATION,registrationId);
        }
        var outcome=switch(receipt.outcome()) {
            case UNINVITED -> NO_INVITATION;
            case WAIT_INVITER -> WAIT_INVITER;
            case SELF_INVITE,INVITER_NOT_EARLIER -> INVALID_INVITATION;
            case BOUND -> QUALIFIED;
        };
        return new FirstRechargeObservation(id,outcome,registrationId);
    }
    private static Result result(RegistrationRepository.Session tx,FirstRechargeObservation observation,Payment payment) {
        if (observation.outcome()!=QUALIFIED) {
            return new Result(observation.outcome(),null);
        }
        var registration=tx.byId(observation.registrationId());
        if (registration==null || registration.outcome()!=RegistrationReceipt.Outcome.BOUND
                || payment.receipt().outcome()!=PaymentReceipt.Outcome.ACCEPTED || !payment.receipt().first()
                || !registration.fact().owner().equals(payment.owner())) {
            throw new ReferralException("REFERRAL_STORAGE_FAILURE");
        }
        var relation=new RegistrationQualification(registration.fact(),registration.inviterRegistration());
        return new Result(QUALIFIED,new FirstRechargeQualification(payment.receipt().fact(),payment.owner(),relation));
    }
}
