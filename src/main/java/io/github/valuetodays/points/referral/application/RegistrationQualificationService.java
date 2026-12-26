package io.github.valuetodays.points.referral.application;

import io.github.valuetodays.points.referral.domain.*;
import java.util.Objects;
import java.util.Optional;

/** Internal qualification by authoritative stored registration id only; never a grant or marketing command. */
public final class RegistrationQualificationService {
    private final RegistrationRepository repository;

    public RegistrationQualificationService(RegistrationRepository repository) {
        this.repository=Objects.requireNonNull(repository);
    }

    public Optional<RegistrationQualification> qualify(String registrationId) {
        requireIdentity(registrationId);
        return repository.write(tx->{
            var receipt=required(tx,registrationId);
            if (tx.hasRegistrationQualification(registrationId)) {
                return Optional.of(fromStored(receipt));
            }
            if (receipt.outcome()!=RegistrationReceipt.Outcome.BOUND) {
                return Optional.empty();
            }
            var qualification=fromStored(receipt);
            tx.insertRegistrationQualification(registrationId);
            return Optional.of(qualification);
        });
    }

    /** Read existing qualification only, without resolving invitations or materializing new facts. */
    public Optional<RegistrationQualification> find(String registrationId) {
        requireIdentity(registrationId);
        return repository.read(tx->{
            var receipt=required(tx,registrationId);
            return tx.hasRegistrationQualification(registrationId)?Optional.of(fromStored(receipt)):Optional.empty();
        });
    }

    private static RegistrationQualification fromStored(RegistrationReceipt receipt) {
        if (receipt.outcome()!=RegistrationReceipt.Outcome.BOUND) {
            throw new ReferralException("REFERRAL_STORAGE_FAILURE");
        }
        return new RegistrationQualification(receipt.fact(),receipt.inviterRegistration());
    }
    private static RegistrationReceipt required(RegistrationRepository.Session tx,String id) {
        var result=tx.byId(id);
        if (result==null) {
            throw new ReferralException("REGISTRATION_NOT_FOUND");
        }
        return result;
    }
    private static void requireIdentity(String value) {
        if (value==null || value.isBlank()) {
            throw new ReferralException("INVALID_IDENTITY");
        }
    }
}
