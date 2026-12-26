package io.github.valuetodays.points.referral.application;

import io.github.valuetodays.points.domain.OwnerRef;
import io.github.valuetodays.points.referral.domain.RegistrationReceipt;
import io.github.valuetodays.points.referral.domain.FirstRechargeObservation;
import java.util.function.Function;

/** Each callback runs within one independent referral transaction. Null denotes no stored fact. */
public interface RegistrationRepository {
    <T> T write(Function<Session,T> action);
    <T> T read(Function<Session,T> action);
    interface Session {
        RegistrationReceipt byId(String id);
        RegistrationReceipt byOwner(OwnerRef owner);
        RegistrationReceipt byMessage(String source,String message);
        void insert(RegistrationReceipt receipt);
        void insertMessage(String source,String message,String registrationId);
        void attachProof(String registrationId,String inviterRegistrationId);
        boolean hasRegistrationQualification(String registrationId);
        void insertRegistrationQualification(String registrationId);
        FirstRechargeObservation firstRechargeObservation(String paymentId);
        void saveFirstRechargeObservation(FirstRechargeObservation observation);
    }
}
