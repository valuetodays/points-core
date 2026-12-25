package io.github.valuetodays.points.marketing.infrastructure;

import io.github.valuetodays.points.marketing.application.EventReceiptRepository;
import io.github.valuetodays.points.marketing.domain.BusinessEvent;
import io.github.valuetodays.points.marketing.domain.EventException;
import io.github.valuetodays.points.marketing.domain.EventReceipt;
import io.github.valuetodays.points.marketing.domain.EventReceiptResult;

import java.nio.file.Path;
import java.sql.*;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import static io.github.valuetodays.points.marketing.domain.EventReceiptResult.Disposition.*;

/** Durable fact and message aliases; internal qualification work can join the same transaction. */
public final class SqliteEventReceiptRepository implements EventReceiptRepository {
    private final String url;
    private final Clock clock;

    public SqliteEventReceiptRepository(Path database, Clock clock) {
        url = "jdbc:sqlite:" + Objects.requireNonNull(database).toAbsolutePath();
        this.clock = Objects.requireNonNull(clock);
        try (var c = connect(); var s = c.createStatement()) {
            s.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS marketing_event_fact (
                        domain TEXT NOT NULL, fact_id TEXT NOT NULL,
                        source TEXT NOT NULL, event_id TEXT NOT NULL,
                        event_type TEXT NOT NULL, schema_version INTEGER NOT NULL,
                        occurred_at TEXT NOT NULL, validated_at TEXT NOT NULL, received_at TEXT NOT NULL,
                        subject_id TEXT NOT NULL, beneficiary_id TEXT NOT NULL, account_id TEXT NOT NULL,
                        PRIMARY KEY(domain,fact_id)
                    ) STRICT
                    """);
            s.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS marketing_event_attribute (
                        domain TEXT NOT NULL, fact_id TEXT NOT NULL, name TEXT NOT NULL,
                        kind TEXT NOT NULL, text_value TEXT, integer_value INTEGER,
                        PRIMARY KEY(domain,fact_id,name),
                        FOREIGN KEY(domain,fact_id) REFERENCES marketing_event_fact(domain,fact_id),
                        CHECK((kind='TEXT' AND text_value IS NOT NULL AND integer_value IS NULL)
                           OR (kind='INTEGER' AND text_value IS NULL AND integer_value IS NOT NULL)
                           OR (kind='BOOLEAN' AND text_value IS NULL AND integer_value IS NOT NULL AND integer_value IN(0,1)))
                    ) STRICT
                    """);
            s.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS marketing_event_message (
                        source TEXT NOT NULL, event_id TEXT NOT NULL, domain TEXT NOT NULL, fact_id TEXT NOT NULL,
                        PRIMARY KEY(source,event_id),
                        FOREIGN KEY(domain,fact_id) REFERENCES marketing_event_fact(domain,fact_id)
                    ) STRICT
                    """);
        } catch (SQLException ex) {
            throw new EventException("EVENT_STORAGE_FAILURE");
        }
    }

    Connection connect() throws SQLException {
        var c = DriverManager.getConnection(url);
        try (var s = c.createStatement()) {
            s.execute("PRAGMA busy_timeout = 10000");
            s.execute("PRAGMA foreign_keys = ON");
            return c;
        } catch (SQLException ex) {
            try {
                c.close();
            } catch (SQLException closeFailure) {
                ex.addSuppressed(closeFailure);
            }
            throw ex;
        }
    }

    @Override
    public EventReceiptResult receive(BusinessEvent event) {
        return receiveWith(event, (connection, receipt) -> receipt);
    }

    @FunctionalInterface
    interface ReceiptWork<T> {
        T apply(Connection connection, EventReceiptResult receipt) throws SQLException;
    }

    /** Package-private transaction hook; no separate connection or commit inside the callback. */
    <T> T receiveWith(BusinessEvent event, ReceiptWork<T> work) {
        Objects.requireNonNull(event);
        Objects.requireNonNull(work);
        // BEGIN IMMEDIATE reserves the writer before deduplication reads (no deferred read-to-write race).
        try (var c = connect(); var transaction = c.createStatement()) {
            transaction.execute("BEGIN IMMEDIATE");
            try {
                var receipt = receiveInTransaction(c,event);
                T result = work.apply(c,receipt);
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
            var failure = new EventException("EVENT_STORAGE_FAILURE");
            failure.initCause(ex);
            throw failure;
        }
    }

    private EventReceiptResult receiveInTransaction(Connection c, BusinessEvent event) throws SQLException {
        var linked = findMessage(c,event.message());
        if (linked != null) {
            var original = findFact(c,linked);
            if (original == null) {
                throw new EventException("EVENT_STORAGE_FAILURE");
            }
            if (!event.sameFact(original.event())) {
                throw new EventException("MESSAGE_CONFLICT");
            }
            return new EventReceiptResult(MESSAGE_REPLAY,original);
        }
        var original = findFact(c,event.fact());
        if (original != null) {
            if (!event.sameFact(original.event())) {
                throw new EventException("FACT_CONFLICT");
            }
            insertMessage(c,event);
            return new EventReceiptResult(FACT_REPLAY,original);
        }

        Instant receivedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (receivedAt.isBefore(event.validatedAt()) || receivedAt.isBefore(event.occurredAt())) {
            throw new EventException("INVALID_RECEIPT_TIME");
        }
        var receipt = new EventReceipt(event,receivedAt);
        insertFact(c,receipt);
        insertAttributes(c,event);
        insertMessage(c,event);
        return new EventReceiptResult(RECEIVED,receipt);
    }

    private static BusinessEvent.FactIdentity findMessage(Connection c, BusinessEvent.MessageIdentity message) throws SQLException {
        try (var s=c.prepareStatement("SELECT domain,fact_id FROM marketing_event_message WHERE source=? AND event_id=?")) {
            s.setString(1,message.source());
            s.setString(2,message.eventId());
            try (var r=s.executeQuery()) {
                return r.next() ? new BusinessEvent.FactIdentity(r.getString(1),r.getString(2)) : null;
            }
        }
    }

    private static EventReceipt findFact(Connection c,BusinessEvent.FactIdentity fact) throws SQLException {
        try (var s=c.prepareStatement("""
                SELECT source,event_id,event_type,schema_version,occurred_at,validated_at,received_at,
                       subject_id,beneficiary_id,account_id
                FROM marketing_event_fact WHERE domain=? AND fact_id=?
                """)) {
            bindFact(s,fact);
            try (var r=s.executeQuery()) {
                if (!r.next()) {
                    return null;
                }
                var originalMessage = new BusinessEvent.MessageIdentity(r.getString(1),r.getString(2));
                var event = new BusinessEvent(originalMessage,fact,r.getString(3),r.getInt(4),
                        Instant.parse(r.getString(5)),Instant.parse(r.getString(6)),r.getString(8),
                        r.getString(9),r.getString(10),readAttributes(c,fact));
                return new EventReceipt(event,Instant.parse(r.getString(7)));
            }
        }
    }

    private static Map<String,Object> readAttributes(Connection c, BusinessEvent.FactIdentity fact) throws SQLException {
        var attributes = new HashMap<String,Object>();
        try (var s=c.prepareStatement("SELECT name,kind,text_value,integer_value FROM marketing_event_attribute WHERE domain=? AND fact_id=?")) {
            bindFact(s,fact);
            try (var r=s.executeQuery()) {
                while (r.next()) {
                    Object value = switch (r.getString(2)) {
                        case "TEXT" -> r.getString(3);
                        case "INTEGER" -> r.getLong(4);
                        case "BOOLEAN" -> r.getLong(4)==1L;
                        default -> throw new EventException("EVENT_STORAGE_FAILURE");
                    };
                    attributes.put(r.getString(1),value);
                }
            }
        }
        return attributes;
    }

    private static void insertFact(Connection c,EventReceipt receipt) throws SQLException {
        var e=receipt.event();
        try (var s=c.prepareStatement("""
                INSERT INTO marketing_event_fact(domain,fact_id,source,event_id,event_type,schema_version,
                    occurred_at,validated_at,received_at,subject_id,beneficiary_id,account_id)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?)
                """)) {
            bindFact(s,e.fact());
            s.setString(3,e.message().source());
            s.setString(4,e.message().eventId());
            s.setString(5,e.eventType());
            s.setInt(6,e.schemaVersion());
            s.setString(7,e.occurredAt().toString());
            s.setString(8,e.validatedAt().toString());
            s.setString(9,receipt.receivedAt().toString());
            s.setString(10,e.subjectId());
            s.setString(11,e.beneficiaryId());
            s.setString(12,e.accountId());
            s.executeUpdate();
        }
    }

    private static void insertAttributes(Connection c,BusinessEvent e) throws SQLException {
        try (var s=c.prepareStatement("""
                INSERT INTO marketing_event_attribute(domain,fact_id,name,kind,text_value,integer_value)
                VALUES (?,?,?,?,?,?)
                """)) {
            for (var field:e.attributes().entrySet()) {
                bindFact(s,e.fact());
                s.setString(3,field.getKey());
                s.setNull(5,Types.VARCHAR);
                s.setNull(6,Types.BIGINT);
                switch (field.getValue()) {
                    case String value -> { s.setString(4,"TEXT"); s.setString(5,value); }
                    case Long value -> { s.setString(4,"INTEGER"); s.setLong(6,value); }
                    case Boolean value -> { s.setString(4,"BOOLEAN"); s.setLong(6,value ? 1L : 0L); }
                    default -> throw new EventException("INVALID_EVENT_ATTRIBUTE");
                }
                s.executeUpdate();
            }
        }
    }

    private static void insertMessage(Connection c,BusinessEvent e) throws SQLException {
        try (var s=c.prepareStatement("INSERT INTO marketing_event_message(source,event_id,domain,fact_id) VALUES (?,?,?,?)")) {
            s.setString(1,e.message().source());
            s.setString(2,e.message().eventId());
            s.setString(3,e.fact().domain());
            s.setString(4,e.fact().factId());
            s.executeUpdate();
        }
    }

    private static void bindFact(PreparedStatement s,BusinessEvent.FactIdentity fact) throws SQLException {
        s.setString(1,fact.domain());
        s.setString(2,fact.factId());
    }
}
