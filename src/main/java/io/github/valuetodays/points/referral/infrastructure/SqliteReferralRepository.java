package io.github.valuetodays.points.referral.infrastructure;

import io.github.valuetodays.points.domain.OwnerRef;
import io.github.valuetodays.points.referral.application.RegistrationRepository;
import io.github.valuetodays.points.referral.domain.*;
import java.nio.file.Path;
import java.sql.*;
import java.time.Instant;
import java.util.Objects;
import java.util.function.Function;

/** Dedicated referral database; no core, marketing or recharge tables accessed. */
public final class SqliteReferralRepository implements RegistrationRepository {
    private final String url;

    public SqliteReferralRepository(Path database) {
        url="jdbc:sqlite:"+Objects.requireNonNull(database).toAbsolutePath();
        transaction(true,c->{
            try(var s=c.createStatement()) {
                s.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS referral_registration (
                        registration_id TEXT PRIMARY KEY NOT NULL,
                        owner_type TEXT NOT NULL, owner_id TEXT NOT NULL,
                        account_id TEXT NOT NULL,
                        point_scale INTEGER NOT NULL CHECK(point_scale BETWEEN 0 AND 18),
                        occurred_at TEXT NOT NULL, received_at TEXT NOT NULL,
                        inviter_type TEXT, inviter_id TEXT,
                        inviter_registration_id TEXT REFERENCES referral_registration(registration_id),
                        UNIQUE(owner_type,owner_id),
                        CHECK((inviter_type IS NULL)=(inviter_id IS NULL)),
                        CHECK(inviter_registration_id IS NULL OR
                            (inviter_type IS NOT NULL AND
                             (inviter_type<>owner_type OR inviter_id<>owner_id) AND
                             inviter_registration_id<>registration_id))
                    ) STRICT
                    """);
                s.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS referral_registration_message (
                        source TEXT NOT NULL, message_id TEXT NOT NULL,
                        registration_id TEXT NOT NULL REFERENCES referral_registration(registration_id),
                        PRIMARY KEY(source,message_id)
                    ) STRICT
                    """);
                s.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS referral_registration_qualification (
                        registration_id TEXT PRIMARY KEY NOT NULL REFERENCES referral_registration(registration_id)
                    ) STRICT
                    """);
                s.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS referral_first_recharge_observation (
                        payment_id TEXT PRIMARY KEY NOT NULL,
                        outcome TEXT NOT NULL CHECK(outcome IN ('WAIT_REGISTRATION','WAIT_INVITER','NO_INVITATION',
                            'INVALID_INVITATION','BEFORE_REGISTRATION','QUALIFIED')),
                        registration_id TEXT REFERENCES referral_registration(registration_id),
                        CHECK((outcome='WAIT_REGISTRATION')=(registration_id IS NULL))
                    ) STRICT
                    """);
                s.executeUpdate("""
                    CREATE UNIQUE INDEX IF NOT EXISTS referral_one_qualified_first_recharge
                    ON referral_first_recharge_observation(registration_id) WHERE outcome='QUALIFIED'
                    """);
            } catch(SQLException ex) {
                throw storage(ex);
            }
            return null;
        });
    }
    public <T> T write(Function<Session,T> action) {
        return transaction(true,c->action.apply(new SqlSession(c)));
    }
    public <T> T read(Function<Session,T> action) {
        return transaction(false,c->action.apply(new SqlSession(c)));
    }
    private <T> T transaction(boolean write,Function<Connection,T> action) {
        try(var c=DriverManager.getConnection(url);var s=c.createStatement()) {
            s.execute("PRAGMA foreign_keys=ON");
            s.execute("PRAGMA busy_timeout=10000");
            if (!write) {
                s.execute("PRAGMA query_only=ON");
            }
            s.execute(write?"BEGIN IMMEDIATE":"BEGIN");
            try {
                var value=action.apply(c);
                s.execute("COMMIT");
                return value;
            } catch(RuntimeException|Error|SQLException ex) {
                try {
                    s.execute("ROLLBACK");
                } catch(SQLException rollback) {
                    ex.addSuppressed(rollback);
                }
                throw ex;
            }
        } catch(SQLException ex) {
            throw storage(ex);
        }
    }
    private static ReferralException storage(SQLException ex) {
        var failure=new ReferralException("REFERRAL_STORAGE_FAILURE");
        failure.initCause(ex);
        return failure;
    }

    private static final class SqlSession implements Session {
        private final Connection c;
        private record Stored(RegistrationFact fact,Instant receivedAt,String proofId) {}
        SqlSession(Connection c) { this.c=c; }

        private Stored find(String sql,String... args) {
            try(var p=c.prepareStatement(sql)) {
                for (int i=0;i<args.length;i++) {
                    p.setString(i+1,args[i]);
                }
                try(var r=p.executeQuery()) {
                    if (!r.next()) {
                        return null;
                    }
                    var inviterType=r.getString("inviter_type");
                    var inviter=inviterType==null?null:new OwnerRef(inviterType,r.getString("inviter_id"));
                    var fact=new RegistrationFact(r.getString("registration_id"),
                            new OwnerRef(r.getString("owner_type"),r.getString("owner_id")),
                            r.getString("account_id"),r.getInt("point_scale"),
                            Instant.parse(r.getString("occurred_at")),inviter);
                    return new Stored(fact,Instant.parse(r.getString("received_at")),r.getString("inviter_registration_id"));
                }
            } catch(SQLException ex) {
                throw storage(ex);
            }
        }
        private Stored storedId(String id) {
            return find("SELECT * FROM referral_registration WHERE registration_id=?",id);
        }
        private RegistrationReceipt receipt(Stored stored) {
            if (stored==null) {
                return null;
            }
            var proof=stored.proofId()==null?null:storedId(stored.proofId());
            if (stored.proofId()!=null && proof==null) {
                throw new ReferralException("REFERRAL_STORAGE_FAILURE");
            }
            return new RegistrationReceipt(stored.fact(),stored.receivedAt(),proof==null?null:proof.fact());
        }
        public RegistrationReceipt byId(String id) {
            return receipt(storedId(id));
        }
        public RegistrationReceipt byOwner(OwnerRef owner) {
            return receipt(find("SELECT * FROM referral_registration WHERE owner_type=? AND owner_id=?",
                    owner.type(),owner.id()));
        }
        public RegistrationReceipt byMessage(String source,String message) {
            return receipt(find("""
                SELECT r.* FROM referral_registration r JOIN referral_registration_message m
                ON r.registration_id=m.registration_id WHERE m.source=? AND m.message_id=?
                """,source,message));
        }
        public void insert(RegistrationReceipt receipt) {
            var f=receipt.fact();
            try(var p=c.prepareStatement("""
                INSERT INTO referral_registration(registration_id,owner_type,owner_id,account_id,
                    point_scale,occurred_at,received_at,inviter_type,inviter_id,inviter_registration_id)
                VALUES(?,?,?,?,?,?,?,?,?,?)
                """)) {
                p.setString(1,f.registrationId());p.setString(2,f.owner().type());p.setString(3,f.owner().id());
                p.setString(4,f.accountId());p.setInt(5,f.pointScale());p.setString(6,f.occurredAt().toString());
                p.setString(7,receipt.receivedAt().toString());
                p.setString(8,f.inviter()==null?null:f.inviter().type());
                p.setString(9,f.inviter()==null?null:f.inviter().id());
                p.setString(10,receipt.inviterRegistration()==null?null:receipt.inviterRegistration().registrationId());
                p.executeUpdate();
            } catch(SQLException ex) {
                throw storage(ex);
            }
        }
        public void insertMessage(String source,String message,String registrationId) {
            try(var p=c.prepareStatement("INSERT INTO referral_registration_message(source,message_id,registration_id) VALUES(?,?,?)")) {
                p.setString(1,source);p.setString(2,message);p.setString(3,registrationId);
                p.executeUpdate();
            } catch(SQLException ex) {
                throw storage(ex);
            }
        }
        public boolean hasRegistrationQualification(String registrationId) {
            try(var p=c.prepareStatement("SELECT 1 FROM referral_registration_qualification WHERE registration_id=?")) {
                p.setString(1,registrationId);
                try(var rows=p.executeQuery()) {
                    return rows.next();
                }
            } catch(SQLException ex) {
                throw storage(ex);
            }
        }
        public void insertRegistrationQualification(String registrationId) {
            var receipt=byId(registrationId);
            if (receipt==null || receipt.outcome()!=RegistrationReceipt.Outcome.BOUND) {
                throw new ReferralException("REGISTRATION_NOT_QUALIFIED");
            }
            try(var p=c.prepareStatement("INSERT INTO referral_registration_qualification(registration_id) VALUES(?)")) {
                p.setString(1,registrationId);
                p.executeUpdate();
            } catch(SQLException ex) {
                throw storage(ex);
            }
        }
        public FirstRechargeObservation firstRechargeObservation(String paymentId) {
            try(var p=c.prepareStatement("SELECT outcome,registration_id FROM referral_first_recharge_observation WHERE payment_id=?")) {
                p.setString(1,paymentId);
                try(var rows=p.executeQuery()) {
                    if (!rows.next()) {
                        return null;
                    }
                    return new FirstRechargeObservation(paymentId,FirstRechargeObservation.Outcome.valueOf(rows.getString(1)),rows.getString(2));
                }
            } catch(SQLException ex) {
                throw storage(ex);
            }
        }
        public void saveFirstRechargeObservation(FirstRechargeObservation observation) {
            try(var p=c.prepareStatement("""
                INSERT INTO referral_first_recharge_observation(payment_id,outcome,registration_id) VALUES(?,?,?)
                ON CONFLICT(payment_id) DO UPDATE SET outcome=excluded.outcome, registration_id=excluded.registration_id
                WHERE referral_first_recharge_observation.outcome IN ('WAIT_REGISTRATION','WAIT_INVITER')
                  AND (referral_first_recharge_observation.registration_id IS NULL OR
                       referral_first_recharge_observation.registration_id=excluded.registration_id)
                """)) {
                p.setString(1,observation.paymentId());
                p.setString(2,observation.outcome().name());
                p.setString(3,observation.registrationId());
                if (p.executeUpdate()!=1) {
                    throw new ReferralException("REFERRAL_STORAGE_FAILURE");
                }
            } catch(SQLException ex) {
                throw storage(ex);
            }
        }
        public void attachProof(String registrationId,String inviterRegistrationId) {
            try(var p=c.prepareStatement("""
                UPDATE referral_registration SET inviter_registration_id=?
                WHERE registration_id=? AND inviter_registration_id IS NULL
                    AND EXISTS (SELECT 1 FROM referral_registration proof
                        WHERE proof.registration_id=? AND proof.owner_type=referral_registration.inviter_type
                              AND proof.owner_id=referral_registration.inviter_id)
                """)) {
                p.setString(1,inviterRegistrationId);p.setString(2,registrationId);p.setString(3,inviterRegistrationId);
                if (p.executeUpdate()!=1) {
                    throw new ReferralException("REFERRAL_STORAGE_FAILURE");
                }
            } catch(SQLException ex) {
                throw storage(ex);
            }
        }
    }
}
