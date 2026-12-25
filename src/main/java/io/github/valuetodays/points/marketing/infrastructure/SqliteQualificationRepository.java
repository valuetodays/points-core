package io.github.valuetodays.points.marketing.infrastructure;

import io.github.valuetodays.points.marketing.application.QualificationRepository;
import io.github.valuetodays.points.marketing.domain.*;
import java.nio.file.Path;
import java.sql.*;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import static io.github.valuetodays.points.marketing.domain.EventReceiptResult.Disposition.RECEIVED;

/** Receipt, all campaign decisions and aliases share the existing SQLite write transaction. */
public final class SqliteQualificationRepository implements QualificationRepository {
    private final SqliteEventReceiptRepository receipts;
    private final QualificationEvaluator evaluator = new QualificationEvaluator();

    public SqliteQualificationRepository(Path database, Clock clock) {
        new SqliteCampaignRepository(database);
        receipts = new SqliteEventReceiptRepository(database,clock);
        try (var c=receipts.connect();var s=c.createStatement()) {
            s.executeUpdate("""
                CREATE TABLE IF NOT EXISTS marketing_qualification (
                    domain TEXT NOT NULL, fact_id TEXT NOT NULL, decision_count INTEGER NOT NULL CHECK(decision_count >= 0),
                    PRIMARY KEY(domain,fact_id),
                    FOREIGN KEY(domain,fact_id) REFERENCES marketing_event_fact(domain,fact_id)
                ) STRICT
                """);
            s.executeUpdate("""
                CREATE TABLE IF NOT EXISTS marketing_qualification_decision (
                    domain TEXT NOT NULL, fact_id TEXT NOT NULL, campaign_id TEXT NOT NULL,
                    campaign_version INTEGER NOT NULL CHECK(campaign_version >= 0),
                    event_revision INTEGER CHECK(event_revision > 0 AND event_revision <= campaign_version),
                    event_status TEXT NOT NULL CHECK(event_status IN ('DRAFT','SCHEDULED','ACTIVE','PAUSED','ENDED')),
                    receipt_status TEXT NOT NULL CHECK(receipt_status IN ('DRAFT','SCHEDULED','ACTIVE','PAUSED','ENDED')),
                    outcome TEXT NOT NULL CHECK(outcome IN ('QUALIFIED','NO_PUBLISHED_REVISION','EVENT_NOT_ACTIVE',
                        'EVENT_TYPE_MISMATCH','RECEIPT_NOT_ACTIVE','CONDITION_NOT_MATCHED','CONDITION_REJECTED')),
                    reason TEXT,
                    PRIMARY KEY(domain,fact_id,campaign_id),
                    FOREIGN KEY(domain,fact_id) REFERENCES marketing_qualification(domain,fact_id),
                    FOREIGN KEY(campaign_id) REFERENCES marketing_campaign(id),
                    CHECK((event_revision IS NULL AND outcome='NO_PUBLISHED_REVISION') OR
                          (event_revision IS NOT NULL AND outcome<>'NO_PUBLISHED_REVISION')),
                    CHECK((outcome='CONDITION_REJECTED' AND reason IS NOT NULL AND
                          reason IN ('CONDITION_SCHEMA_MISMATCH','MISSING_CONDITION_ATTRIBUTE')) OR
                          (outcome<>'CONDITION_REJECTED' AND reason IS NULL))
                ) STRICT
                """);
        } catch (SQLException ex) {
            throw storageFailure(ex);
        }
    }

    @Override
    public QualificationResult qualify(BusinessEvent event, EventSchema schema) {
        return qualifyWith(event,schema,(c,result)->result);
    }

    @FunctionalInterface
    interface QualificationWork<T> {
        T apply(Connection connection,QualificationResult result) throws SQLException;
    }

    <T> T qualifyWith(BusinessEvent event,EventSchema schema,QualificationWork<T> work) {
        return receipts.receiveWith(event,(c,result)->{
            var fact = result.receipt().event().fact();
            List<QualificationDecision> decisions;
            if (result.disposition()==RECEIVED) {
                // The receipt transaction already owns SQLite's writer lock before this history read.
                decisions=evaluator.evaluate(result.receipt(),schema,SqliteCampaignRepository.loadAllInTransaction(c));
                store(c,fact,decisions);
            } else {
                decisions=read(c,fact);
            }
            return work.apply(c,new QualificationResult(result.disposition(),result.receipt(),decisions));
        });
    }

    private static void store(Connection c,BusinessEvent.FactIdentity fact,List<QualificationDecision> decisions) throws SQLException {
        try (var s=c.prepareStatement("INSERT INTO marketing_qualification(domain,fact_id,decision_count) VALUES (?,?,?)")) {
            bind(s,fact);
            s.setInt(3,decisions.size());
            if (s.executeUpdate()!=1) {
                throw new EventException("EVENT_STORAGE_FAILURE");
            }
        }
        try (var s=c.prepareStatement("""
                INSERT INTO marketing_qualification_decision(domain,fact_id,campaign_id,campaign_version,event_revision,
                    event_status,receipt_status,outcome,reason) VALUES (?,?,?,?,?,?,?,?,?)
                """)) {
            for (var decision:decisions) {
                bind(s,fact);
                s.setString(3,decision.campaignId());
                s.setLong(4,decision.campaignVersion());
                if (decision.eventRevision()==null) {
                    s.setNull(5,Types.BIGINT);
                } else {
                    s.setLong(5,decision.eventRevision());
                }
                s.setString(6,decision.eventStatus().name());
                s.setString(7,decision.receiptStatus().name());
                s.setString(8,decision.outcome().name());
                s.setString(9,decision.reason());
                if (s.executeUpdate()!=1) {
                    throw new EventException("EVENT_STORAGE_FAILURE");
                }
            }
        }
    }

    private static List<QualificationDecision> read(Connection c,BusinessEvent.FactIdentity fact) throws SQLException {
        long count;
        try (var s=c.prepareStatement("SELECT decision_count FROM marketing_qualification WHERE domain=? AND fact_id=?")) {
            bind(s,fact);
            try (var rows=s.executeQuery()) {
                if (!rows.next()) {
                    // A2-only receipts cannot be retroactively qualified against today's history.
                    throw new EventException("QUALIFICATION_NOT_FROZEN");
                }
                count=rows.getLong(1);
            }
        }
        var decisions=new ArrayList<QualificationDecision>();
        try (var s=c.prepareStatement("""
                SELECT campaign_id,campaign_version,event_revision,event_status,receipt_status,outcome,reason
                FROM marketing_qualification_decision WHERE domain=? AND fact_id=?
                """)) {
            bind(s,fact);
            try (var rows=s.executeQuery()) {
                while (rows.next()) {
                    long revision=rows.getLong(3);
                    Long nullableRevision=rows.wasNull()?null:revision;
                    decisions.add(new QualificationDecision(rows.getString(1),rows.getLong(2),nullableRevision,
                            Campaign.Status.valueOf(rows.getString(4)),Campaign.Status.valueOf(rows.getString(5)),
                            QualificationDecision.Outcome.valueOf(rows.getString(6)),rows.getString(7)));
                }
            } catch (IllegalArgumentException ex) {
                throw storageFailure(ex);
            }
        }
        if (decisions.size()!=count) {
            throw new EventException("EVENT_STORAGE_FAILURE");
        }
        decisions.sort(Comparator.comparing(QualificationDecision::campaignId));
        return List.copyOf(decisions);
    }

    private static void bind(PreparedStatement s,BusinessEvent.FactIdentity fact) throws SQLException {
        s.setString(1,fact.domain());
        s.setString(2,fact.factId());
    }

    private static EventException storageFailure(Exception ex) {
        var failure=new EventException("EVENT_STORAGE_FAILURE");
        failure.initCause(ex);
        return failure;
    }
}
