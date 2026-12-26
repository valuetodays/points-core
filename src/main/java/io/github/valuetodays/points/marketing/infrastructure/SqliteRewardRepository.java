package io.github.valuetodays.points.marketing.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;
import io.github.valuetodays.points.application.GrantItem;
import io.github.valuetodays.points.application.Correction;
import io.github.valuetodays.points.application.GrantReceipt;
import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.marketing.application.*;
import io.github.valuetodays.points.marketing.domain.*;
import java.nio.file.Path;
import java.sql.*;
import java.time.*;
import java.util.*;
import static io.github.valuetodays.points.marketing.application.RewardIntakeResult.State.*;
import static io.github.valuetodays.points.marketing.domain.EventReceiptResult.Disposition.RECEIVED;

/** The qualification transaction owns the same writer lock as budget and frequency occupation. */
public final class SqliteRewardRepository implements RewardIntakeRepository, RewardCorrectionRepository, PersistentCampaignRewardQuery.Repository {
    private static final ObjectMapper JSON=new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final SqliteQualificationRepository qualifications;
    private final SqliteEventReceiptRepository receipts;
    private final Clock clock;

    public SqliteRewardRepository(Path db,Clock clock) {
        this.clock=Objects.requireNonNull(clock);
        qualifications=new SqliteQualificationRepository(db,clock);
        receipts=new SqliteEventReceiptRepository(db,clock);
        try (var c=receipts.connect();var s=c.createStatement()) {
            s.executeUpdate("""
                CREATE TABLE IF NOT EXISTS marketing_reward_fact_fence (
                    domain TEXT NOT NULL, fact_id TEXT NOT NULL,
                    PRIMARY KEY(domain,fact_id)
                ) STRICT
                """);
            s.executeUpdate("""
                CREATE TABLE IF NOT EXISTS marketing_reward_plan (
                    domain TEXT NOT NULL, fact_id TEXT NOT NULL,
                    selection_count INTEGER NOT NULL CHECK(selection_count>=0),
                    PRIMARY KEY(domain,fact_id),
                    FOREIGN KEY(domain,fact_id) REFERENCES marketing_qualification(domain,fact_id)
                ) STRICT
                """);
            s.executeUpdate("""
                CREATE TABLE IF NOT EXISTS marketing_reward_selection (
                    domain TEXT NOT NULL, fact_id TEXT NOT NULL, campaign_id TEXT NOT NULL,
                    revision INTEGER NOT NULL CHECK(revision>0),
                    units INTEGER NOT NULL CHECK(units>0), scale INTEGER NOT NULL CHECK(scale BETWEEN 0 AND 18),
                    nature TEXT NOT NULL, source_domain TEXT NOT NULL, source_type TEXT NOT NULL, source_reference TEXT NOT NULL,
                    expires_at TEXT, purposes_json TEXT NOT NULL,
                    state TEXT NOT NULL CHECK(state IN ('PENDING','BUDGET_INSUFFICIENT','UNKNOWN','SUCCEEDED','FAILED_FINAL')),
                    PRIMARY KEY(domain,fact_id,campaign_id),
                    FOREIGN KEY(domain,fact_id) REFERENCES marketing_reward_plan(domain,fact_id),
                    FOREIGN KEY(domain,fact_id,campaign_id) REFERENCES marketing_qualification_decision(domain,fact_id,campaign_id)
                ) STRICT
                """);
            s.executeUpdate("""
                CREATE TABLE IF NOT EXISTS marketing_reward_completion (
                    domain TEXT NOT NULL, fact_id TEXT NOT NULL, campaign_id TEXT NOT NULL,
                    grant_id TEXT NOT NULL UNIQUE, batch_id TEXT NOT NULL UNIQUE,
                    PRIMARY KEY(domain,fact_id,campaign_id),
                    FOREIGN KEY(domain,fact_id,campaign_id) REFERENCES marketing_reward_selection(domain,fact_id,campaign_id)
                ) STRICT
                """);
            s.executeUpdate("""
                CREATE TABLE IF NOT EXISTS marketing_reward_execution (
                    domain TEXT NOT NULL, fact_id TEXT NOT NULL, campaign_id TEXT NOT NULL,
                    marker TEXT NOT NULL CHECK(marker IN ('TRACKED','FENCED') OR marker LIKE 'A:%'),
                    PRIMARY KEY(domain,fact_id,campaign_id,marker),
                    FOREIGN KEY(domain,fact_id,campaign_id) REFERENCES marketing_reward_selection(domain,fact_id,campaign_id)
                ) STRICT
                """);
            s.executeUpdate("""
                CREATE TABLE IF NOT EXISTS marketing_reward_correction (
                    domain TEXT NOT NULL, fact_id TEXT NOT NULL,
                    original_domain TEXT NOT NULL, original_fact_id TEXT NOT NULL, campaign_id TEXT NOT NULL,
                    PRIMARY KEY(domain,fact_id),
                    FOREIGN KEY(domain,fact_id) REFERENCES marketing_event_fact(domain,fact_id)
                ) STRICT
                """);
            s.executeUpdate("""
                CREATE INDEX IF NOT EXISTS marketing_reward_correction_target
                ON marketing_reward_correction(original_domain,original_fact_id,campaign_id)
                """);
            s.executeUpdate("""
                CREATE TABLE IF NOT EXISTS marketing_reward_revocation (
                    domain TEXT NOT NULL, fact_id TEXT NOT NULL, campaign_id TEXT NOT NULL,
                    receipt_id TEXT UNIQUE,
                    available INTEGER, pending INTEGER, frozen INTEGER, consumed INTEGER, expired INTEGER, revoked INTEGER,
                    PRIMARY KEY(domain,fact_id,campaign_id),
                    FOREIGN KEY(domain,fact_id,campaign_id) REFERENCES marketing_reward_completion(domain,fact_id,campaign_id),
                    CHECK((receipt_id IS NOT NULL AND available IS NULL AND pending IS NULL AND frozen IS NULL
                        AND consumed IS NULL AND expired IS NULL AND revoked IS NULL)
                        OR (receipt_id IS NULL AND available IS NOT NULL AND pending IS NOT NULL AND frozen IS NOT NULL
                        AND consumed IS NOT NULL AND expired IS NOT NULL AND revoked IS NOT NULL
                        AND available>=0 AND pending>=0 AND frozen>=0 AND consumed>=0 AND expired>=0 AND revoked>=0))
                ) STRICT
                """);
            s.executeUpdate("""
                CREATE TABLE IF NOT EXISTS marketing_reward_partial_authorization (
                    domain TEXT NOT NULL, fact_id TEXT NOT NULL,
                    original_domain TEXT NOT NULL, original_fact_id TEXT NOT NULL, campaign_id TEXT NOT NULL,
                    units INTEGER NOT NULL CHECK(units>0), scale INTEGER NOT NULL CHECK(scale BETWEEN 0 AND 18),
                    receipt_id TEXT UNIQUE,
                    PRIMARY KEY(domain,fact_id),
                    FOREIGN KEY(domain,fact_id) REFERENCES marketing_event_fact(domain,fact_id),
                    FOREIGN KEY(original_domain,original_fact_id,campaign_id)
                        REFERENCES marketing_reward_completion(domain,fact_id,campaign_id)
                ) STRICT
                """);
            s.executeUpdate("""
                CREATE INDEX IF NOT EXISTS marketing_reward_partial_target ON marketing_reward_partial_authorization
                (original_domain,original_fact_id,campaign_id)
                """);
        } catch (SQLException ex) {
            throw failure(ex);
        }
    }

    @Override
    public CampaignRewardSummary campaignRewardSummary(String campaignId) {
        try (var c=receipts.connect();var transaction=c.createStatement()) {
            transaction.execute("PRAGMA query_only=ON");
            transaction.execute("BEGIN");
            var campaign=SqliteCampaignRepository.findInTransaction(c,campaignId)
                    .orElseThrow(()->new CampaignException("CAMPAIGN_NOT_FOUND"));
            var revisions=campaign.revisions();
            if (revisions.isEmpty()) {
                throw new CampaignException("CAMPAIGN_NOT_PUBLISHED");
            }
            var revision=revisions.getLast();
            var config=revision.config();
            var counts=new EnumMap<RewardIntakeResult.State,Long>(RewardIntakeResult.State.class);
            for (var state:RewardIntakeResult.State.values()) {
                counts.put(state,0L);
            }
            long occupied=0;
            long succeeded=0;
            try (var query=c.prepareStatement("""
                    SELECT units,scale,state FROM marketing_reward_selection WHERE campaign_id=?
                    """)) {
                query.setString(1,campaignId);
                try (var rows=query.executeQuery()) {
                    while (rows.next()) {
                        var state=RewardIntakeResult.State.valueOf(rows.getString(3));
                        var units=rows.getLong(1);
                        if (rows.getInt(2)!=config.scale()) {
                            throw new CampaignException("BUDGET_SCALE_MISMATCH");
                        }
                        counts.put(state,Math.addExact(counts.get(state),1L));
                        if (state==PENDING || state==UNKNOWN || state==SUCCEEDED) {
                            occupied=Math.addExact(occupied,units);
                        }
                        if (state==SUCCEEDED) {
                            succeeded=Math.addExact(succeeded,units);
                        }
                    }
                }
            }
            var maximum=config.budgetMaximumUnits();
            if (maximum!=null && occupied>maximum) {
                throw new CampaignException("BUDGET_BELOW_OCCUPIED");
            }
            transaction.execute("COMMIT");
            return new CampaignRewardSummary(campaignId,revision.number(),config.scale(),maximum,
                    occupied,succeeded,maximum==null?null:maximum-occupied,counts);
        } catch (ArithmeticException ex) {
            throw new CampaignException("BUDGET_OVERFLOW");
        } catch (SQLException ex) {
            throw failure(ex);
        }
    }

    @Override
    public FactAudit auditFact(BusinessEvent.FactIdentity fact) {
        try (var c=receipts.connect();var transaction=c.createStatement()) {
            transaction.execute("PRAGMA query_only=ON");
            transaction.execute("BEGIN");
            var original=SqliteEventReceiptRepository.findFact(c,fact);
            boolean frozen;
            try (var query=c.prepareStatement("SELECT 1 FROM marketing_reward_plan WHERE domain=? AND fact_id=?")) {
                bind(query,fact);
                try (var rows=query.executeQuery()) {
                    frozen=rows.next();
                }
            }
            var campaigns=new ArrayList<String>();
            try (var query=c.prepareStatement("""
                    SELECT campaign_id FROM marketing_reward_selection WHERE domain=? AND fact_id=?
                    UNION SELECT campaign_id FROM marketing_reward_correction WHERE original_domain=? AND original_fact_id=?
                    ORDER BY campaign_id
                    """)) {
                bind(query,fact);
                query.setString(3,fact.domain());
                query.setString(4,fact.factId());
                try (var rows=query.executeQuery()) {
                    while (rows.next()) {
                        campaigns.add(rows.getString(1));
                    }
                }
            }
            var decisions=frozen?SqliteQualificationRepository.read(c,fact):List.<QualificationDecision>of();
            var result=new FactAudit(original==null?null:original.event(),frozen,factFenced(c,fact),campaigns,decisions);
            transaction.execute("COMMIT");
            return result;
        } catch (SQLException ex) {
            throw failure(ex);
        }
    }

    @Override
    public AuditSnapshot auditSnapshot(BusinessEvent.FactIdentity fact,String campaignId) {
        try (var c=receipts.connect();var transaction=c.createStatement()) {
            transaction.execute("PRAGMA query_only=ON");
            transaction.execute("BEGIN");
            var original=SqliteEventReceiptRepository.findFact(c,fact);
            boolean frozen;
            try (var query=c.prepareStatement("SELECT 1 FROM marketing_reward_plan WHERE domain=? AND fact_id=?")) {
                bind(query,fact);
                try (var rows=query.executeQuery()) {
                    frozen=rows.next();
                }
            }
            var selected=original==null || !frozen?null:read(c,original).stream()
                    .filter(x->x.plan().campaignId().equals(campaignId)).findFirst().orElse(null);
            var link=completion(c,fact,campaignId);
            var corrections=new ArrayList<BusinessEvent>();
            try (var query=c.prepareStatement("""
                    SELECT domain,fact_id FROM marketing_reward_correction
                    WHERE original_domain=? AND original_fact_id=? AND campaign_id=? ORDER BY domain,fact_id
                    """)) {
                bind(query,fact);
                query.setString(3,campaignId);
                try (var rows=query.executeQuery()) {
                    while (rows.next()) {
                        var receipt=SqliteEventReceiptRepository.findFact(c,new BusinessEvent.FactIdentity(rows.getString(1),rows.getString(2)));
                        if (receipt==null) {
                            throw new EventException("EVENT_STORAGE_FAILURE");
                        }
                        corrections.add(receipt.event());
                    }
                }
            }
            FullRecord full=null;
            try (var query=c.prepareStatement("""
                    SELECT receipt_id FROM marketing_reward_revocation WHERE domain=? AND fact_id=? AND campaign_id=?
                    """)) {
                bind(query,fact);
                query.setString(3,campaignId);
                try (var rows=query.executeQuery()) {
                    if (rows.next()) {
                        full=new FullRecord(rows.getString(1));
                    }
                }
            }
            var partials=new ArrayList<PartialAuthorization>();
            try (var query=c.prepareStatement("""
                    SELECT domain,fact_id,units,scale,receipt_id FROM marketing_reward_partial_authorization
                    WHERE original_domain=? AND original_fact_id=? AND campaign_id=? ORDER BY domain,fact_id
                    """)) {
                bind(query,fact);
                query.setString(3,campaignId);
                try (var rows=query.executeQuery()) {
                    while (rows.next()) {
                        partials.add(new PartialAuthorization(new BusinessEvent.FactIdentity(rows.getString(1),rows.getString(2)),
                                fact,campaignId,new Quantity(rows.getLong(3),rows.getInt(4)),rows.getString(5)));
                    }
                }
            }
            transaction.execute("COMMIT");
            return new AuditSnapshot(original==null?null:original.event(),frozen,selected,link,corrections,full,partials);
        } catch (SQLException ex) {
            throw failure(ex);
        }
    }

    @Override
    public EventReceiptResult recordPartialAuthorization(BusinessEvent event,BusinessEvent.FactIdentity original,String campaignId,Quantity quantity) {
        return receipts.receiveWith(event,(c,result)->{
            if (result.disposition()!=RECEIVED) {
                var saved=partialAuthorization(c,event.fact());
                if (!saved.original().equals(original) || !saved.campaignId().equals(campaignId) || !saved.quantity().equals(quantity)) {
                    throw new EventException("REWARD_REVOCATION_MISMATCH");
                }
                return result;
            }
            var plan=selection(c,original,campaignId).plan();
            if (!plan.beneficiaryId().equals(event.beneficiaryId()) || !plan.accountId().equals(event.accountId())) {
                throw new EventException("CORRECTION_ORIGINAL_MISMATCH");
            }
            var responsibility=responsibility(c,original,campaignId);
            var prior=readFullRevocation(c,original,campaignId);
            if (prior==null || prior.state()!=RewardRevocationResult.State.WAIT_COORDINATION) {
                throw new EventException("REWARD_NOT_WAITING_COORDINATION");
            }
            if (quantity.scale()!=responsibility.original().scale() || quantity.units()<=0
                    || quantity.units()>=responsibility.original().units() || quantity.units()>responsibility.remaining().units()) {
                throw new EventException("INVALID_PARTIAL_QUANTITY");
            }
            try (var insert=c.prepareStatement("""
                    INSERT INTO marketing_reward_partial_authorization(domain,fact_id,original_domain,original_fact_id,campaign_id,units,scale)
                    VALUES (?,?,?,?,?,?,?)
                    """)) {
                bind(insert,event.fact());
                insert.setString(3,original.domain());
                insert.setString(4,original.factId());
                insert.setString(5,campaignId);
                insert.setLong(6,quantity.units());
                insert.setInt(7,quantity.scale());
                insert.executeUpdate();
            }
            return result;
        });
    }

    @Override
    public PartialAuthorization partialAuthorization(BusinessEvent.FactIdentity authorization) {
        return fulfillmentWrite(c->partialAuthorization(c,authorization));
    }

    private static PartialAuthorization partialAuthorization(Connection c,BusinessEvent.FactIdentity authorization) throws SQLException {
        try (var query=c.prepareStatement("""
                SELECT original_domain,original_fact_id,campaign_id,units,scale,receipt_id
                FROM marketing_reward_partial_authorization WHERE domain=? AND fact_id=?
                """)) {
            bind(query,authorization);
            try (var rows=query.executeQuery()) {
                if (!rows.next()) {
                    throw new EventException("PARTIAL_AUTHORIZATION_NOT_FOUND");
                }
                return new PartialAuthorization(authorization,new BusinessEvent.FactIdentity(rows.getString(1),rows.getString(2)),
                        rows.getString(3),new Quantity(rows.getLong(4),rows.getInt(5)),rows.getString(6));
            }
        }
    }

    @Override
    public void recordPartialSuccess(BusinessEvent.FactIdentity authorization,String receiptId) {
        fulfillmentWrite(c->{
            var saved=partialAuthorization(c,authorization);
            if (receiptId==null || receiptId.isBlank()) {
                throw new EventException("REWARD_REVOCATION_MISMATCH");
            }
            if (saved.receiptId()!=null) {
                if (!saved.receiptId().equals(receiptId)) {
                    throw new EventException("REWARD_REVOCATION_MISMATCH");
                }
                return null;
            }
            var responsibility=responsibility(c,saved.original(),saved.campaignId());
            if (saved.quantity().scale()!=responsibility.remaining().scale()
                    || saved.quantity().units()>responsibility.remaining().units()) {
                throw new EventException("REWARD_REVOCATION_MISMATCH");
            }
            try (var update=c.prepareStatement("""
                    UPDATE marketing_reward_partial_authorization SET receipt_id=? WHERE domain=? AND fact_id=? AND receipt_id IS NULL
                    """)) {
                update.setString(1,receiptId);
                update.setString(2,authorization.domain());
                update.setString(3,authorization.factId());
                if (update.executeUpdate()!=1) {
                    throw new EventException("EVENT_STORAGE_FAILURE");
                }
            }
            return null;
        });
    }

    @Override
    public Responsibility responsibility(BusinessEvent.FactIdentity fact,String campaignId) {
        return fulfillmentWrite(c->responsibility(c,fact,campaignId));
    }

    private static Responsibility responsibility(Connection c,BusinessEvent.FactIdentity fact,String campaignId) throws SQLException {
        var selection=selection(c,fact,campaignId);
        var plan=selection.plan();
        if (!corrected(c,fact,campaignId,plan.beneficiaryId(),plan.accountId())) {
            throw new EventException("CORRECTION_NOT_FOUND");
        }
        if (selection.state()!=SUCCEEDED || completion(c,fact,campaignId)==null) {
            throw new EventException("REWARD_NOT_GRANTED");
        }
        var original=plan.item().quantity();
        long partial=0;
        try (var query=c.prepareStatement("""
                SELECT units,scale FROM marketing_reward_partial_authorization
                WHERE original_domain=? AND original_fact_id=? AND campaign_id=? AND receipt_id IS NOT NULL
                """)) {
            bind(query,fact);
            query.setString(3,campaignId);
            try (var rows=query.executeQuery()) {
                while (rows.next()) {
                    long units=rows.getLong(1);
                    if (rows.getInt(2)!=original.scale() || units<=0 || units>original.units()-partial) {
                        throw new EventException("REWARD_REVOCATION_MISMATCH");
                    }
                    partial+=units;
                }
            }
        }
        var full=readFullRevocation(c,fact,campaignId);
        if (full!=null && full.state()==RewardRevocationResult.State.REVOKED) {
            if (partial!=0) {
                throw new EventException("REWARD_REVOCATION_MISMATCH");
            }
            partial=original.units();
        }
        return new Responsibility(original,new Quantity(partial,original.scale()),new Quantity(original.units()-partial,original.scale()));
    }

    @Override
    public RewardRevocationResult readFullRevocation(BusinessEvent.FactIdentity fact,String campaignId) {
        return fulfillmentWrite(c->readFullRevocation(c,fact,campaignId));
    }

    private static RewardRevocationResult readFullRevocation(Connection c,BusinessEvent.FactIdentity fact,String campaignId) throws SQLException {
        try (var query=c.prepareStatement("""
                SELECT receipt_id,available,pending,frozen,consumed,expired,revoked FROM marketing_reward_revocation
                WHERE domain=? AND fact_id=? AND campaign_id=?
                """)) {
            bind(query,fact);
            query.setString(3,campaignId);
            try (var rows=query.executeQuery()) {
                if (!rows.next()) {
                    return null;
                }
                var quantity=selection(c,fact,campaignId).plan().item().quantity();
                var link=completion(c,fact,campaignId);
                if (link==null) {
                    throw new EventException("REWARD_COMPLETION_NOT_FOUND");
                }
                String receipt=rows.getString(1);
                if (receipt!=null) {
                    return new RewardRevocationResult(quantity,receipt,null);
                }
                int scale=quantity.scale();
                var current=new Correction.Revocable(link.batchId(),new Quantity(rows.getLong(2),scale),
                        new Quantity(rows.getLong(3),scale),new Quantity(rows.getLong(4),scale),new Quantity(rows.getLong(5),scale),
                        new Quantity(rows.getLong(6),scale),new Quantity(rows.getLong(7),scale));
                return new RewardRevocationResult(quantity,null,new Correction.Shortfall(link.batchId(),quantity,current));
            }
        }
    }

    @Override
    public RewardRevocationResult recordFullRevocation(BusinessEvent.FactIdentity fact,String campaignId,RewardRevocationResult result) {
        return fulfillmentWrite(c->{
            var selection=selection(c,fact,campaignId);
            var plan=selection.plan();
            var link=completion(c,fact,campaignId);
            if (selection.state()!=SUCCEEDED || link==null || !corrected(c,fact,campaignId,plan.beneficiaryId(),plan.accountId())
                    || !plan.item().quantity().equals(result.requested())) {
                throw new EventException("REWARD_REVOCATION_MISMATCH");
            }
            var prior=readFullRevocation(c,fact,campaignId);
            if (prior!=null && prior.state()==RewardRevocationResult.State.REVOKED) {
                // Concurrent rejected attempts must never overwrite an already saved success.
                if (result.receiptId()!=null && !prior.receiptId().equals(result.receiptId())) {
                    throw new EventException("REWARD_REVOCATION_MISMATCH");
                }
                return prior;
            }
            var shortage=result.shortfall();
            if ((result.receiptId()==null)==(shortage==null)) {
                throw new EventException("REWARD_REVOCATION_MISMATCH");
            }
            try (var statement=c.prepareStatement("""
                    INSERT INTO marketing_reward_revocation(domain,fact_id,campaign_id,receipt_id,available,pending,frozen,consumed,expired,revoked)
                    VALUES (?,?,?,?,?,?,?,?,?,?)
                    ON CONFLICT(domain,fact_id,campaign_id) DO UPDATE SET receipt_id=excluded.receipt_id,
                    available=excluded.available,pending=excluded.pending,frozen=excluded.frozen,consumed=excluded.consumed,
                    expired=excluded.expired,revoked=excluded.revoked
                    """)) {
                bind(statement,fact);
                statement.setString(3,campaignId);
                statement.setString(4,result.receiptId());
                if (shortage==null) {
                    for (int i=5;i<=10;i++) {
                        statement.setNull(i,Types.BIGINT);
                    }
                } else {
                    if (!link.batchId().equals(shortage.batchId()) || !result.requested().equals(shortage.requested())
                            || !link.batchId().equals(shortage.current().batchId())) {
                        throw new EventException("REWARD_REVOCATION_MISMATCH");
                    }
                    var current=shortage.current();
                    var components=List.of(current.available(),current.pending(),current.frozen(),current.consumed(),current.expired(),current.revoked());
                    long total=0;
                    for (int i=0;i<components.size();i++) {
                        var component=components.get(i);
                        if (component.scale()!=result.requested().scale()) {
                            throw new EventException("REWARD_REVOCATION_MISMATCH");
                        }
                        total=Math.addExact(total,component.units());
                        statement.setLong(i+5,component.units());
                    }
                    if (total!=result.requested().units() || current.remaining().units()>=total) {
                        throw new EventException("REWARD_REVOCATION_MISMATCH");
                    }
                }
                statement.executeUpdate();
            }
            return result;
        });
    }

    @Override
    public EventReceiptResult recordCorrection(BusinessEvent event,BusinessEvent.FactIdentity original,String campaignId) {
        return receipts.receiveWith(event,(c,result)->{
            if (result.disposition()==RECEIVED) {
                var originalReceipt=SqliteEventReceiptRepository.findFact(c,original);
                if (originalReceipt!=null && (!originalReceipt.event().beneficiaryId().equals(event.beneficiaryId())
                        || !originalReceipt.event().accountId().equals(event.accountId()))) {
                    throw new EventException("CORRECTION_ORIGINAL_MISMATCH");
                }
                try (var insert=c.prepareStatement("""
                        INSERT INTO marketing_reward_correction(domain,fact_id,original_domain,original_fact_id,campaign_id)
                        VALUES (?,?,?,?,?)
                        """)) {
                    bind(insert,event.fact());
                    insert.setString(3,original.domain());
                    insert.setString(4,original.factId());
                    insert.setString(5,campaignId);
                    insert.executeUpdate();
                }
            } else {
                try (var query=c.prepareStatement("""
                        SELECT 1 FROM marketing_reward_correction WHERE domain=? AND fact_id=?
                        AND original_domain=? AND original_fact_id=? AND campaign_id=?
                        """)) {
                    bind(query,event.fact());
                    query.setString(3,original.domain());
                    query.setString(4,original.factId());
                    query.setString(5,campaignId);
                    try (var rows=query.executeQuery()) {
                        if (!rows.next()) {
                            throw new EventException("CORRECTION_NOT_FOUND");
                        }
                    }
                }
            }
            return result;
        });
    }

    @Override
    public RewardCorrectionRepository.Check fenceCorrection(BusinessEvent.FactIdentity fact,String campaignId) {
        return fulfillmentWrite(c->{
            var selection=selection(c,fact,campaignId);
            var plan=selection.plan();
            if (!corrected(c,fact,campaignId,plan.beneficiaryId(),plan.accountId())) {
                throw new EventException("CORRECTION_NOT_FOUND");
            }
            var state=selection.state();
            var link=completion(c,fact,campaignId);
            if (state==SUCCEEDED && link==null) {
                throw new EventException("REWARD_COMPLETION_NOT_FOUND");
            }
            if (state!=SUCCEEDED && link!=null) {
                throw new EventException("EVENT_STORAGE_FAILURE");
            }
            if (state!=PENDING && state!=UNKNOWN) {
                return new RewardCorrectionRepository.Check(new RewardFulfillmentRepository.Termination(state,plan,link),null);
            }
            String blocker=null;
            if (hasActive(c,fact,campaignId)) {
                blocker="REWARD_EXECUTION_IN_PROGRESS";
            } else if (state==UNKNOWN && !hasMarker(c,fact,campaignId,"TRACKED") && !hasMarker(c,fact,campaignId,"FENCED")) {
                blocker="REWARD_TERMINATION_UNPROVEN";
            } else if (!hasMarker(c,fact,campaignId,"FENCED")) {
                addMarker(c,fact,campaignId,"FENCED");
                if (state==PENDING) {
                    updateState(c,fact,campaignId,PENDING,UNKNOWN);
                }
                state=UNKNOWN;
            }
            return new RewardCorrectionRepository.Check(new RewardFulfillmentRepository.Termination(state,plan,link),blocker);
        });
    }

    private static boolean corrected(Connection c,BusinessEvent.FactIdentity original,String campaignId,
                                     String beneficiary,String account) throws SQLException {
        try (var query=c.prepareStatement("""
                SELECT 1 FROM marketing_reward_correction r
                JOIN marketing_event_fact e ON e.domain=r.domain AND e.fact_id=r.fact_id
                WHERE r.original_domain=? AND r.original_fact_id=? AND r.campaign_id=?
                AND e.beneficiary_id=? AND e.account_id=?
                """)) {
            bind(query,original);
            query.setString(3,campaignId);
            query.setString(4,beneficiary);
            query.setString(5,account);
            try (var rows=query.executeQuery()) {
                return rows.next();
            }
        }
    }

    /** Trusted upstream correction barrier for all activities of one business fact.
     * Not evidence of an ungranted reward or permission to release an occupation. */
    public void fenceFact(BusinessEvent.FactIdentity fact) {
        Objects.requireNonNull(fact);
        fulfillmentWrite(c->{
            try (var s=c.prepareStatement("INSERT INTO marketing_reward_fact_fence(domain,fact_id) VALUES(?,?) ON CONFLICT DO NOTHING")) {
                bind(s,fact);
                s.executeUpdate();
            }
            return null;
        });
    }

    @Override
    public List<String> fenceAndListCampaigns(BusinessEvent.FactIdentity fact) {
        fenceFact(fact);
        return fulfillmentWrite(c->{
            var campaigns=new ArrayList<String>();
            try (var s=c.prepareStatement("""
                    SELECT campaign_id FROM marketing_reward_selection WHERE domain=? AND fact_id=? ORDER BY campaign_id
                    """)) {
                bind(s,fact);
                try (var rows=s.executeQuery()) {
                    while (rows.next()) {
                        campaigns.add(rows.getString(1));
                    }
                }
            }
            return List.copyOf(campaigns);
        });
    }

    private static boolean factFenced(Connection c,BusinessEvent.FactIdentity fact) throws SQLException {
        try (var s=c.prepareStatement("SELECT 1 FROM marketing_reward_fact_fence WHERE domain=? AND fact_id=?")) {
            bind(s,fact);
            try (var rows=s.executeQuery()) {
                return rows.next();
            }
        }
    }

    @Override
    public RewardIntakeResult receive(BusinessEvent event,EventSchema schema,int accountScale) {
        return qualifications.qualifyWith(event,schema,(c,q)->{
            if (q.disposition()!=RECEIVED) {
                return new RewardIntakeResult(q,read(c,q.receipt()));
            }
            var campaigns=SqliteCampaignRepository.loadAllInTransaction(c);
            var plans=new RewardPlanner().plan(q,schema,campaigns,accountScale,frequencyHistory(c));
            var selections=new ArrayList<RewardIntakeResult.Selection>();
            for (var plan:plans) {
                if (factFenced(c,plan.fact()) || corrected(c,plan.fact(),plan.campaignId(),plan.beneficiaryId(),plan.accountId())) {
                    selections.add(new RewardIntakeResult.Selection(plan,FAILED_FINAL));
                    continue;
                }
                var campaign=campaigns.stream().filter(x->x.id().equals(plan.campaignId())).findFirst().orElseThrow();
                var config=campaign.revisionAt(q.receipt().receivedAt()).orElseThrow().config();
                var assessed=new BudgetEvaluator().assess(config.budgetMaximumUnits(),config.scale(),
                        plan.item().quantity(),budgetHistory(c,campaign.id()));
                selections.add(new RewardIntakeResult.Selection(plan,assessed.available()?PENDING:BUDGET_INSUFFICIENT));
            }
            store(c,q.receipt().event().fact(),selections);
            return new RewardIntakeResult(q,selections);
        });
    }


    /**
     * Internal persistence input, not evidence in itself. CONFIRMED_TERMINATED_UNGRANTED
     * requires authoritative proof of no grant, no in-flight or possible late submission,
     * and permanent termination. The future fulfillment coordinator must establish that
     * proof before calling this method; a timeout or absent lookup is only UNKNOWN.
     */
    public enum TrustedOutcome { UNKNOWN, SUCCEEDED, CONFIRMED_TERMINATED_UNGRANTED }

    /** Record a trusted conclusion on an existing selected reward, never a new grant. */
    public RewardIntakeResult.State recordTrustedOutcome(BusinessEvent.FactIdentity fact,String campaignId,TrustedOutcome outcome) {
        if (fact==null || fact.domain()==null || fact.domain().isBlank()
                || fact.factId()==null || fact.factId().isBlank() || campaignId==null || campaignId.isBlank() || outcome==null) {
            throw new EventException("INVALID_REWARD_OUTCOME");
        }
        var target=switch (outcome) {
            case UNKNOWN -> UNKNOWN;
            case SUCCEEDED -> SUCCEEDED;
            case CONFIRMED_TERMINATED_UNGRANTED -> FAILED_FINAL;
        };
        // A single persisted state determines both budget and frequency occupation.
        // Use the same SQLite writer lock as intake and campaign budget publication.
        try (var c=receipts.connect();var transaction=c.createStatement()) {
            transaction.execute("BEGIN IMMEDIATE");
            try {
                RewardIntakeResult.State current;
                try (var query=c.prepareStatement("""
                        SELECT state FROM marketing_reward_selection WHERE domain=? AND fact_id=? AND campaign_id=?
                        """)) {
                    bind(query,fact);
                    query.setString(3,campaignId);
                    try (var rows=query.executeQuery()) {
                        if (!rows.next()) {
                            throw new EventException("REWARD_SELECTION_NOT_FOUND");
                        }
                        current=RewardIntakeResult.State.valueOf(rows.getString(1));
                    }
                }
                if (current!=target) {
                    var original=SqliteEventReceiptRepository.findFact(c,fact).event();
                    if (corrected(c,fact,campaignId,original.beneficiaryId(),original.accountId())) {
                        throw new EventException("REWARD_OUTCOME_CONFLICT");
                    }
                    if (target!=UNKNOWN && (hasMarker(c,fact,campaignId,"TRACKED")
                            || hasMarker(c,fact,campaignId,"FENCED") || hasActive(c,fact,campaignId))) {
                        throw new EventException("REWARD_OUTCOME_CONFLICT");
                    }
                    if (current!=PENDING && current!=UNKNOWN) {
                        throw new EventException("REWARD_OUTCOME_CONFLICT");
                    }
                    try (var update=c.prepareStatement("""
                            UPDATE marketing_reward_selection SET state=?
                            WHERE domain=? AND fact_id=? AND campaign_id=? AND state=?
                            """)) {
                        update.setString(1,target.name());
                        update.setString(2,fact.domain());
                        update.setString(3,fact.factId());
                        update.setString(4,campaignId);
                        update.setString(5,current.name());
                        if (update.executeUpdate()!=1) {
                            throw new EventException("EVENT_STORAGE_FAILURE");
                        }
                    }
                }
                transaction.execute("COMMIT");
                return target;
            } catch (SQLException | RuntimeException | Error ex) {
                try {
                    transaction.execute("ROLLBACK");
                } catch (SQLException rollbackFailure) {
                    ex.addSuppressed(rollbackFailure);
                }
                throw ex;
            }
        } catch (SQLException ex) {
            throw failure(ex);
        }
    }

    @Override
    public RewardFulfillmentRepository.Work begin(BusinessEvent.FactIdentity fact,String campaignId) {
        return fulfillmentWork(fact,campaignId,false);
    }

    @Override
    public RewardFulfillmentRepository.Work resume(BusinessEvent.FactIdentity fact,String campaignId) {
        return fulfillmentWork(fact,campaignId,true);
    }

    private RewardFulfillmentRepository.Work fulfillmentWork(BusinessEvent.FactIdentity fact,String campaignId,boolean recovery) {
        return fulfillmentWrite(c->{
            var selection=selection(c,fact,campaignId);
            var completion=completion(c,fact,campaignId);
            if (selection.state()==SUCCEEDED) {
                if (completion==null) {
                    throw new EventException("REWARD_COMPLETION_NOT_FOUND");
                }
                return new RewardFulfillmentRepository.Work(selection.plan(),completion,null);
            }
            if (completion!=null) {
                throw new EventException("EVENT_STORAGE_FAILURE");
            }
            var plan=selection.plan();
            if (factFenced(c,fact) || corrected(c,fact,campaignId,plan.beneficiaryId(),plan.accountId())) {
                throw new EventException("REWARD_CORRECTED");
            }
            if (selection.state()==UNKNOWN) {
                if (hasMarker(c,fact,campaignId,"FENCED")) {
                    throw new EventException("REWARD_TERMINATION_FENCED");
                }
                if (recovery) {
                    return registerAttempt(c,fact,campaignId,selection.plan());
                }
                throw new EventException("REWARD_OUTCOME_UNKNOWN");
            }
            if (recovery || selection.state()!=PENDING) {
                throw new EventException("REWARD_NOT_EXECUTABLE");
            }
            addMarker(c,fact,campaignId,"TRACKED");
            updateState(c,fact,campaignId,PENDING,UNKNOWN);
            return registerAttempt(c,fact,campaignId,selection.plan());
        });
    }


    private static RewardFulfillmentRepository.Work registerAttempt(Connection c,BusinessEvent.FactIdentity fact,String campaignId,
                                                                      RewardPlanner.Plan plan) throws SQLException {
        var attempt="A:"+UUID.randomUUID();
        addMarker(c,fact,campaignId,attempt);
        return new RewardFulfillmentRepository.Work(plan,null,attempt);
    }

    private static void addMarker(Connection c,BusinessEvent.FactIdentity fact,String campaignId,String marker) throws SQLException {
        try (var s=c.prepareStatement("INSERT INTO marketing_reward_execution(domain,fact_id,campaign_id,marker) VALUES (?,?,?,?)")) {
            bind(s,fact);
            s.setString(3,campaignId);
            s.setString(4,marker);
            s.executeUpdate();
        }
    }

    private static boolean hasMarker(Connection c,BusinessEvent.FactIdentity fact,String campaignId,String marker) throws SQLException {
        try (var s=c.prepareStatement("SELECT 1 FROM marketing_reward_execution WHERE domain=? AND fact_id=? AND campaign_id=? AND marker=?")) {
            bind(s,fact);
            s.setString(3,campaignId);
            s.setString(4,marker);
            try (var rows=s.executeQuery()) {
                return rows.next();
            }
        }
    }

    private static boolean hasActive(Connection c,BusinessEvent.FactIdentity fact,String campaignId) throws SQLException {
        try (var s=c.prepareStatement("SELECT 1 FROM marketing_reward_execution WHERE domain=? AND fact_id=? AND campaign_id=? AND marker LIKE 'A:%'")) {
            bind(s,fact);
            s.setString(3,campaignId);
            try (var rows=s.executeQuery()) {
                return rows.next();
            }
        }
    }

    @Override
    public void endAttempt(BusinessEvent.FactIdentity fact,String campaignId,String attemptId) {
        if (attemptId==null || !attemptId.startsWith("A:")) {
            throw new EventException("INVALID_REWARD_OUTCOME");
        }
        fulfillmentWrite(c->{
            try (var s=c.prepareStatement("DELETE FROM marketing_reward_execution WHERE domain=? AND fact_id=? AND campaign_id=? AND marker=?")) {
                bind(s,fact);
                s.setString(3,campaignId);
                s.setString(4,attemptId);
                s.executeUpdate();
            }
            return null;
        });
    }

    @Override
    public RewardFulfillmentRepository.Termination fenceExpired(BusinessEvent.FactIdentity fact,String campaignId) {
        return fulfillmentWrite(c->{
            var selection=selection(c,fact,campaignId);
            var link=completion(c,fact,campaignId);
            var state=selection.state();
            if (state==SUCCEEDED) {
                if (link==null) {
                    throw new EventException("REWARD_COMPLETION_NOT_FOUND");
                }
                return new RewardFulfillmentRepository.Termination(state,selection.plan(),link);
            }
            if (link!=null) {
                throw new EventException("EVENT_STORAGE_FAILURE");
            }
            if (state==FAILED_FINAL) {
                return new RewardFulfillmentRepository.Termination(state,selection.plan(),null);
            }
            if (state!=PENDING && state!=UNKNOWN) {
                throw new EventException("REWARD_NOT_EXECUTABLE");
            }
            var expires=selection.plan().item().validity().expiresAt();
            if (expires==null || clock.instant().isBefore(expires)) {
                throw new EventException("REWARD_NOT_EXPIRED");
            }
            if (hasActive(c,fact,campaignId)) {
                throw new EventException("REWARD_EXECUTION_IN_PROGRESS");
            }
            if (!hasMarker(c,fact,campaignId,"FENCED")) {
                if (state==UNKNOWN && !hasMarker(c,fact,campaignId,"TRACKED")) {
                    throw new EventException("REWARD_TERMINATION_UNPROVEN");
                }
                addMarker(c,fact,campaignId,"FENCED");
                if (state==PENDING) {
                    updateState(c,fact,campaignId,PENDING,UNKNOWN);
                }
            }
            return new RewardFulfillmentRepository.Termination(UNKNOWN,selection.plan(),null);
        });
    }

    @Override
    public RewardIntakeResult.State confirmFencedUngrant(BusinessEvent.FactIdentity fact,String campaignId) {
        return fulfillmentWrite(c->{
            var current=selection(c,fact,campaignId).state();
            if (current==FAILED_FINAL) {
                return FAILED_FINAL;
            }
            if (current!=UNKNOWN || !hasMarker(c,fact,campaignId,"FENCED") || hasActive(c,fact,campaignId)
                    || completion(c,fact,campaignId)!=null) {
                throw new EventException("REWARD_OUTCOME_CONFLICT");
            }
            updateState(c,fact,campaignId,UNKNOWN,FAILED_FINAL);
            return FAILED_FINAL;
        });
    }

    @Override
    public void complete(BusinessEvent.FactIdentity fact,String campaignId,GrantReceipt receipt) {
        fulfillmentWrite(c->{
            var selection=selection(c,fact,campaignId);
            if (receipt==null || !PersistentRewardFulfillment.requestFor(selection.plan()).equals(receipt.request())) {
                throw new EventException("REWARD_RECEIPT_MISMATCH");
            }
            var link=new RewardFulfillmentRepository.Completion(receipt.id(),receipt.batches().getFirst().id());
            var prior=completion(c,fact,campaignId);
            if (selection.state()==SUCCEEDED) {
                if (!link.equals(prior)) {
                    throw new EventException("REWARD_RECEIPT_MISMATCH");
                }
                return null;
            }
            if (selection.state()!=UNKNOWN || prior!=null) {
                throw new EventException("REWARD_OUTCOME_CONFLICT");
            }
            try (var insert=c.prepareStatement("""
                    INSERT INTO marketing_reward_completion(domain,fact_id,campaign_id,grant_id,batch_id)
                    VALUES (?,?,?,?,?)
                    """)) {
                bind(insert,fact);
                insert.setString(3,campaignId);
                insert.setString(4,link.grantId());
                insert.setString(5,link.batchId());
                insert.executeUpdate();
            }
            updateState(c,fact,campaignId,UNKNOWN,SUCCEEDED);
            return null;
        });
    }

    private static RewardIntakeResult.Selection selection(Connection c,BusinessEvent.FactIdentity fact,String campaignId) throws SQLException {
        if (fact==null || fact.domain()==null || fact.domain().isBlank() || fact.factId()==null
                || fact.factId().isBlank() || campaignId==null || campaignId.isBlank()) {
            throw new EventException("INVALID_REWARD_OUTCOME");
        }
        var receipt=SqliteEventReceiptRepository.findFact(c,fact);
        if (receipt==null) {
            throw new EventException("REWARD_SELECTION_NOT_FOUND");
        }
        return read(c,receipt).stream().filter(s->s.plan().campaignId().equals(campaignId)).findFirst()
                .orElseThrow(()->new EventException("REWARD_SELECTION_NOT_FOUND"));
    }

    private static RewardFulfillmentRepository.Completion completion(Connection c,BusinessEvent.FactIdentity fact,String campaignId) throws SQLException {
        try (var query=c.prepareStatement("""
                SELECT grant_id,batch_id FROM marketing_reward_completion WHERE domain=? AND fact_id=? AND campaign_id=?
                """)) {
            bind(query,fact);
            query.setString(3,campaignId);
            try (var rows=query.executeQuery()) {
                return rows.next()?new RewardFulfillmentRepository.Completion(rows.getString(1),rows.getString(2)):null;
            }
        }
    }

    private static void updateState(Connection c,BusinessEvent.FactIdentity fact,String campaignId,
                                    RewardIntakeResult.State expected,RewardIntakeResult.State target) throws SQLException {
        try (var update=c.prepareStatement("""
                UPDATE marketing_reward_selection SET state=? WHERE domain=? AND fact_id=? AND campaign_id=? AND state=?
                """)) {
            update.setString(1,target.name());
            update.setString(2,fact.domain());
            update.setString(3,fact.factId());
            update.setString(4,campaignId);
            update.setString(5,expected.name());
            if (update.executeUpdate()!=1) {
                throw new EventException("EVENT_STORAGE_FAILURE");
            }
        }
    }

    @FunctionalInterface
    private interface FulfillmentWrite<T> {
        T apply(Connection c) throws SQLException;
    }

    private <T> T fulfillmentWrite(FulfillmentWrite<T> work) {
        try (var c=receipts.connect();var transaction=c.createStatement()) {
            transaction.execute("BEGIN IMMEDIATE");
            try {
                var result=work.apply(c);
                transaction.execute("COMMIT");
                return result;
            } catch (SQLException | RuntimeException | Error ex) {
                try {
                    transaction.execute("ROLLBACK");
                } catch (SQLException rollbackFailure) {
                    ex.addSuppressed(rollbackFailure);
                }
                throw ex;
            }
        } catch (SQLException ex) {
            throw failure(ex);
        }
    }

    /** Shared with publication within its existing writer transaction. */
    static void validatePublishedBudget(Connection c,String campaignId,CampaignConfig config) throws SQLException {
        if (config.budgetMaximumUnits()==null) {
            return;
        }
        // Pre-MKT-04 databases have no reward table and therefore no actual reward occupation.
        try (var s=c.prepareStatement("SELECT 1 FROM sqlite_master WHERE type='table' AND name='marketing_reward_selection'");
             var rows=s.executeQuery()) {
            if (!rows.next()) {
                return;
            }
        }
        new BudgetEvaluator().assess(config.budgetMaximumUnits(),config.scale(),new Quantity(1,config.scale()),
                budgetHistory(c,campaignId));
    }

    private static List<BudgetEvaluator.Occupation> budgetHistory(Connection c,String campaignId) throws SQLException {
        var result=new ArrayList<BudgetEvaluator.Occupation>();
        try (var s=c.prepareStatement("""
                SELECT units,scale,state FROM marketing_reward_selection
                WHERE campaign_id=? AND state<>'BUDGET_INSUFFICIENT'
                """)) {
            s.setString(1,campaignId);
            try (var rows=s.executeQuery()) {
                while (rows.next()) {
                    result.add(new BudgetEvaluator.Occupation(new Quantity(rows.getLong(1),rows.getInt(2)),
                            FrequencyParticipation.State.valueOf(rows.getString(3))));
                }
            }
        }
        return result;
    }

    private static List<FrequencyParticipation> frequencyHistory(Connection c) throws SQLException {
        var result=new ArrayList<FrequencyParticipation>();
        try (var s=c.prepareStatement("""
                SELECT r.campaign_id,r.domain,r.fact_id,f.beneficiary_id,f.occurred_at,r.state
                FROM marketing_reward_selection r JOIN marketing_event_fact f ON f.domain=r.domain AND f.fact_id=r.fact_id
                WHERE r.state<>'BUDGET_INSUFFICIENT'
                """);var rows=s.executeQuery()) {
            while (rows.next()) {
                result.add(new FrequencyParticipation(rows.getString(1),rows.getString(4),
                        new BusinessEvent.FactIdentity(rows.getString(2),rows.getString(3)),Instant.parse(rows.getString(5)),
                        FrequencyParticipation.State.valueOf(rows.getString(6))));
            }
        }
        return result;
    }

    private static void store(Connection c,BusinessEvent.FactIdentity fact,List<RewardIntakeResult.Selection> selections) throws SQLException {
        try (var s=c.prepareStatement("INSERT INTO marketing_reward_plan(domain,fact_id,selection_count) VALUES (?,?,?)")) {
            bind(s,fact);
            s.setInt(3,selections.size());
            s.executeUpdate();
        }
        try (var s=c.prepareStatement("""
                INSERT INTO marketing_reward_selection(domain,fact_id,campaign_id,revision,units,scale,nature,
                    source_domain,source_type,source_reference,expires_at,purposes_json,state) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)
                """)) {
            for (var selected:selections) {
                var p=selected.plan();
                var item=p.item();
                if (item.validity().requestedStart()!=null) {
                    throw new EventException("INVALID_REWARD_PLAN_INPUT");
                }
                bind(s,fact);
                s.setString(3,p.campaignId());
                s.setLong(4,p.revision());
                s.setLong(5,item.quantity().units());
                s.setInt(6,item.quantity().scale());
                s.setString(7,item.nature());
                s.setString(8,item.source().domain());
                s.setString(9,item.source().type());
                s.setString(10,item.source().reference());
                s.setString(11,item.validity().expiresAt()==null?null:item.validity().expiresAt().toString());
                s.setString(12,encodePurposes(item.scope()));
                s.setString(13,selected.state().name());
                s.executeUpdate();
            }
        }
    }

    private static List<RewardIntakeResult.Selection> read(Connection c,EventReceipt receipt) throws SQLException {
        var event=receipt.event();
        long count;
        try (var s=c.prepareStatement("SELECT selection_count FROM marketing_reward_plan WHERE domain=? AND fact_id=?")) {
            bind(s,event.fact());
            try (var rows=s.executeQuery()) {
                if (!rows.next()) {
                    throw new EventException("REWARD_PLAN_NOT_FROZEN");
                }
                count=rows.getLong(1);
            }
        }
        var result=new ArrayList<RewardIntakeResult.Selection>();
        try (var s=c.prepareStatement("""
                SELECT campaign_id,revision,units,scale,nature,source_domain,source_type,source_reference,
                    expires_at,purposes_json,state FROM marketing_reward_selection WHERE domain=? AND fact_id=?
                """)) {
            bind(s,event.fact());
            try (var rows=s.executeQuery()) {
                while (rows.next()) {
                    var expires=rows.getString(9);
                    var item=new GrantItem(rows.getString(5),new SourceRef(rows.getString(6),rows.getString(7),rows.getString(8)),
                            new Quantity(rows.getLong(3),rows.getInt(4)),new ValidityIntent(null,expires==null?null:Instant.parse(expires)),
                            decodePurposes(rows.getString(10)));
                    var plan=new RewardPlanner.Plan(event.fact(),event.beneficiaryId(),event.accountId(),
                            rows.getString(1),rows.getLong(2),item);
                    result.add(new RewardIntakeResult.Selection(plan,RewardIntakeResult.State.valueOf(rows.getString(11))));
                }
            }
        } catch (RuntimeException ex) {
            throw failure(ex);
        }
        if (result.size()!=count) {
            throw new EventException("EVENT_STORAGE_FAILURE");
        }
        result.sort(Comparator.comparing(x->x.plan().campaignId()));
        return List.copyOf(result);
    }

    private static String encodePurposes(UsageScope scope) throws SQLException {
        try {
            return JSON.writeValueAsString(new TreeSet<>(scope.purposes()));
        } catch (Exception ex) {
            throw new SQLException("Invalid reward scope",ex);
        }
    }

    private static UsageScope decodePurposes(String json) throws SQLException {
        try {
            var node=JSON.readTree(json);
            if (!node.isArray()) {
                throw new IllegalArgumentException("Expected purposes array");
            }
            var purposes=new HashSet<String>();
            for (var purpose:node) {
                if (!purpose.isTextual() || !purposes.add(purpose.textValue())) {
                    throw new IllegalArgumentException("Invalid reward purpose");
                }
            }
            return new UsageScope(purposes.isEmpty(),purposes);
        } catch (Exception ex) {
            throw new SQLException("Invalid reward scope",ex);
        }
    }

    private static void bind(PreparedStatement s,BusinessEvent.FactIdentity fact) throws SQLException {
        s.setString(1,fact.domain());
        s.setString(2,fact.factId());
    }

    private static EventException failure(Exception ex) {
        var failure=new EventException("EVENT_STORAGE_FAILURE");
        failure.initCause(ex);
        return failure;
    }
}
