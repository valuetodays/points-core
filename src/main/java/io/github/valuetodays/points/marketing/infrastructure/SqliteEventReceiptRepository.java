package io.github.valuetodays.points.marketing.infrastructure;

import io.github.valuetodays.points.marketing.application.EventReceiptRepository;
import io.github.valuetodays.points.marketing.domain.BusinessEvent;
import io.github.valuetodays.points.marketing.domain.EventReceiptResult;
import java.nio.file.Path;
import java.time.Clock;
import java.sql.*;
import io.github.valuetodays.points.marketing.domain.EventException;

public final class SqliteEventReceiptRepository implements EventReceiptRepository {
    private final String url;

    public SqliteEventReceiptRepository(Path database, Clock clock) {
        url = "jdbc:sqlite:" + database.toAbsolutePath();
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

    private Connection connect() throws SQLException {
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
        throw new UnsupportedOperationException("MKT-02A2 not implemented");
    }
}
