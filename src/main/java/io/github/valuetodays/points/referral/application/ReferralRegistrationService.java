package io.github.valuetodays.points.referral.application;

import io.github.valuetodays.points.referral.domain.*;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.function.Predicate;

/** Entry point for trusted original registration facts, not a registration/account creation service. */
public final class ReferralRegistrationService {
    private final RegistrationRepository repository;
    private final Clock clock;
    private final Predicate<String> trustedSource;

    public ReferralRegistrationService(RegistrationRepository repository,Clock clock,Predicate<String> trustedSource) {
        this.repository=Objects.requireNonNull(repository);
        this.clock=Objects.requireNonNull(clock);
        this.trustedSource=Objects.requireNonNull(trustedSource);
    }
    public RegistrationReceipt confirm(String source,String message,RegistrationFact fact) {
        requireIdentity(source);
        if (!trustedSource.test(source)) {
            throw new ReferralException("REGISTRATION_FORBIDDEN");
        }
        requireIdentity(message);
        if (fact==null) {
            throw new ReferralException("INVALID_IDENTITY");
        }
        return repository.write(tx->{
            var existing=tx.byMessage(source,message);
            if (existing!=null) {
                sameFact(existing,fact);
                return existing;
            }
            existing=tx.byId(fact.registrationId());
            if (existing!=null) {
                sameFact(existing,fact);
                tx.insertMessage(source,message,fact.registrationId());
                return existing;
            }
            if (tx.byOwner(fact.owner())!=null) {
                throw new ReferralException("OWNER_ALREADY_REGISTERED");
            }
            var proof=fact.inviter()==null || fact.owner().equals(fact.inviter())?null:tx.byOwner(fact.inviter());
            var receipt=new RegistrationReceipt(fact,clock.instant().truncatedTo(ChronoUnit.MICROS),
                    proof==null?null:proof.fact());
            tx.insert(receipt);
            tx.insertMessage(source,message,fact.registrationId());
            return receipt;
        });
    }
    public RegistrationReceipt registration(String registrationId) {
        requireIdentity(registrationId);
        return repository.read(tx->required(tx,registrationId));
    }
    /** Internal reconciliation by stored id only; callers cannot supply a substitute inviter proof. */
    public RegistrationReceipt resolve(String registrationId) {
        requireIdentity(registrationId);
        return repository.write(tx->{
            var original=required(tx,registrationId);
            if (original.outcome()!=RegistrationReceipt.Outcome.WAIT_INVITER) {
                return original;
            }
            var proof=tx.byOwner(original.fact().inviter());
            if (proof==null) {
                return original;
            }
            var resolved=original.resolve(proof.fact());
            tx.attachProof(registrationId,proof.fact().registrationId());
            return resolved;
        });
    }
    private static RegistrationReceipt required(RegistrationRepository.Session tx,String id) {
        var receipt=tx.byId(id);
        if (receipt==null) {
            throw new ReferralException("REGISTRATION_NOT_FOUND");
        }
        return receipt;
    }
    private static void sameFact(RegistrationReceipt receipt,RegistrationFact fact) {
        if (!receipt.fact().equals(fact)) {
            throw new ReferralException("IDEMPOTENCY_CONFLICT");
        }
    }
    private static void requireIdentity(String value) {
        if (value==null || value.isBlank()) {
            throw new ReferralException("INVALID_IDENTITY");
        }
    }
}
