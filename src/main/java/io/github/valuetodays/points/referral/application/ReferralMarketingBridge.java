package io.github.valuetodays.points.referral.application;

import io.github.valuetodays.points.application.AccountService;
import io.github.valuetodays.points.domain.DomainException;
import io.github.valuetodays.points.domain.OwnerRef;
import io.github.valuetodays.points.marketing.application.EventSourceAuthorization;
import io.github.valuetodays.points.marketing.application.PersistentRewardIntake;
import io.github.valuetodays.points.marketing.application.RewardIntakeResult;
import io.github.valuetodays.points.marketing.domain.EventSchema;
import io.github.valuetodays.points.marketing.domain.EventSubmission;
import io.github.valuetodays.points.marketing.domain.PaymentFactBinding;
import io.github.valuetodays.points.recharge.application.RechargeRepository;
import io.github.valuetodays.points.referral.domain.*;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import static io.github.valuetodays.points.marketing.domain.EventSchema.Kind.*;
import io.github.valuetodays.points.referral.domain.RegistrationQualification.Role;

/** Trusted, role-specific marketing intake from existing referral qualifications only. */
public final class ReferralMarketingBridge {
    public static final String SOURCE="referral";
    public static final EventSchema REGISTRATION_SCHEMA=new EventSchema("referral.registration.qualified",1,
            RegistrationQualification.FACT_DOMAIN,fields(false));
    public static final EventSchema FIRST_RECHARGE_SCHEMA=new EventSchema("referral.first-recharge.qualified",1,
            FirstRechargeQualification.FACT_DOMAIN,fields(true));
    public static final PaymentFactBinding FIRST_RECHARGE_BINDING=new PaymentFactBinding(FIRST_RECHARGE_SCHEMA,"paid","currency","scale");

    private record Envelope(EventSubmission submission,int accountScale) {}
    private final RegistrationRepository referral;
    private final RechargeRepository recharge;
    private final AccountService accounts;
    private final PersistentRewardIntake marketing;

    public ReferralMarketingBridge(RegistrationRepository referral,RechargeRepository recharge,
                                   AccountService accounts,PersistentRewardIntake marketing) {
        this.referral=Objects.requireNonNull(referral);
        this.recharge=Objects.requireNonNull(recharge);
        this.accounts=Objects.requireNonNull(accounts);
        this.marketing=Objects.requireNonNull(marketing);
    }

    public RewardIntakeResult receiveRegistration(String registrationId,Role role) {
        var event=registrationEvent(referral,accounts,registrationId,role);
        return marketing.receive(SOURCE,event.submission(),event.accountScale());
    }

    public RewardIntakeResult receiveFirstRecharge(String paymentId,Role role) {
        var event=firstRechargeEvent(referral,recharge,accounts,paymentId,role);
        return marketing.receive(SOURCE,event.submission(),event.accountScale());
    }

    /** Verify the entire canonical envelope, not a caller's claimed role, account or payment amount. */
    public static EventSourceAuthorization authorization(RegistrationRepository referral,RechargeRepository recharge,
                                                         AccountService accounts) {
        Objects.requireNonNull(referral);
        Objects.requireNonNull(recharge);
        Objects.requireNonNull(accounts);
        return (source,submission)->{
            if (!SOURCE.equals(source) || submission==null || submission.factId()==null) {
                return false;
            }
            try {
                for (var role:Role.values()) {
                    var prefix=role.name()+":";
                    if (!submission.factId().startsWith(prefix)) {
                        continue;
                    }
                    var id=submission.factId().substring(prefix.length());
                    if (RegistrationQualification.FACT_DOMAIN.equals(submission.factDomain())) {
                        return registrationEvent(referral,accounts,id,role).submission().equals(submission);
                    }
                    if (FirstRechargeQualification.FACT_DOMAIN.equals(submission.factDomain())) {
                        return firstRechargeEvent(referral,recharge,accounts,id,role).submission().equals(submission);
                    }
                }
                return false;
            } catch (ReferralException ex) {
                return false;
            }
        };
    }

    private static Envelope registrationEvent(RegistrationRepository referral,AccountService accounts,String id,Role role) {
        requireRole(role);
        var q=new RegistrationQualificationService(referral).find(id)
                .orElseThrow(()->new ReferralException("REFERRAL_QUALIFICATION_REQUIRED"));
        var f=role==Role.INVITER?q.inviterFact():q.inviteeFact();
        var scale=verifyAccount(accounts,f.beneficiary());
        return new Envelope(expectedRegistration(q,role),scale);
    }

    private static Envelope firstRechargeEvent(RegistrationRepository referral,RechargeRepository recharge,
                                               AccountService accounts,String id,Role role) {
        requireRole(role);
        var q=new FirstRechargeQualificationService(referral,recharge).find(id)
                .map(FirstRechargeQualificationService.Result::qualification)
                .orElseThrow(()->new ReferralException("REFERRAL_QUALIFICATION_REQUIRED"));
        var f=role==Role.INVITER?q.inviterFact():q.inviteeFact();
        var scale=verifyAccount(accounts,f.beneficiary());
        if (recharge.read(tx->tx.hasMatchedRefund(id))) {
            throw new ReferralException("REFERRAL_PAYMENT_REFUNDED");
        }
        return new Envelope(expectedFirstRecharge(q,role),scale);
    }

    // Pure historical envelope construction: audit never invokes live authorization or verifies current account state.
    static EventSubmission expectedRegistration(RegistrationQualification q,Role role) {
        var f=role==Role.INVITER?q.inviterFact():q.inviteeFact();
        var scale=f.beneficiary().pointScale();
        return envelope(REGISTRATION_SCHEMA,f.factId(),q.registrationId(),f.occurredAt(),f.beneficiary(),scale,
                attributes(role,q.registrationId(),f.beneficiary(),scale)).submission();
    }

    static EventSubmission expectedFirstRecharge(FirstRechargeQualification q,Role role) {
        var f=role==Role.INVITER?q.inviterFact():q.inviteeFact();
        var scale=f.beneficiary().pointScale();
        var attributes=attributes(role,q.relation().registrationId(),f.beneficiary(),scale);
        var amount=f.payment().amount();
        attributes.put("paid",amount.units());
        attributes.put("currency",amount.currency());
        attributes.put("scale",(long)amount.scale());
        attributes.put("first",true);
        // A read check only: the later refund/fulfillment fence is not provided by this bridge.
        return envelope(FIRST_RECHARGE_SCHEMA,f.factId(),f.payment().paymentId(),f.occurredAt(),f.beneficiary(),scale,attributes).submission();
    }

    private static int verifyAccount(AccountService accounts,RegistrationFact beneficiary) {
        var account=lookupAccount(accounts,beneficiary.accountId());
        if (!account.owner().equals(beneficiary.owner())) {
            throw new ReferralException("REFERRAL_ACCOUNT_OWNER_MISMATCH");
        }
        if (account.scale()!=beneficiary.pointScale()) {
            throw new ReferralException("REFERRAL_ACCOUNT_SCALE_MISMATCH");
        }
        return account.scale();
    }

    private static io.github.valuetodays.points.domain.PointsAccount lookupAccount(AccountService accounts,String id) {
        try {
            return accounts.account(id).account();
        } catch (DomainException ex) {
            if ("ACCOUNT_NOT_FOUND".equals(ex.code())) {
                throw new ReferralException("REFERRAL_ACCOUNT_NOT_FOUND");
            }
            throw ex;
        }
    }

    private static void requireRole(Role role) {
        if (role==null) {
            throw new ReferralException("INVALID_ROLE");
        }
    }

    private static Map<String,EventSchema.Field> fields(boolean paid) {
        var result=new HashMap<String,EventSchema.Field>();
        result.put("role",new EventSchema.Field(TEXT,true));
        result.put("registrationId",new EventSchema.Field(TEXT,true));
        result.put("beneficiaryRegistrationId",new EventSchema.Field(TEXT,true));
        result.put("pointScale",new EventSchema.Field(INTEGER,true));
        if (paid) {
            result.put("paid",new EventSchema.Field(INTEGER,true));
            result.put("currency",new EventSchema.Field(TEXT,true));
            result.put("scale",new EventSchema.Field(INTEGER,true));
            result.put("first",new EventSchema.Field(BOOLEAN,true));
        }
        return result;
    }

    private static Map<String,Object> attributes(Role role,String registrationId,RegistrationFact beneficiary,int scale) {
        return new HashMap<>(Map.of("role",role.name(),"registrationId",registrationId,
                "beneficiaryRegistrationId",beneficiary.registrationId(),"pointScale",(long)scale));
    }

    private static Envelope envelope(EventSchema schema,String factId,String subjectId,java.time.Instant occurredAt,
                                     RegistrationFact beneficiary,int scale,Map<String,Object> attributes) {
        var submission=new EventSubmission("referral:v1:"+schema.factDomain()+":"+factId,schema.factDomain(),factId,
                schema.eventType(),schema.version(),occurredAt,subjectId,beneficiaryKey(beneficiary.owner()),
                beneficiary.accountId(),attributes);
        return new Envelope(submission,scale);
    }

    private static String beneficiaryKey(OwnerRef owner) {
        return owner.type().length()+":"+owner.type()+owner.id().length()+":"+owner.id();
    }
}
