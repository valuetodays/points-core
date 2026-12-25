package io.github.valuetodays.points.marketing.infrastructure;

import io.github.valuetodays.points.marketing.application.CampaignRepository;
import io.github.valuetodays.points.marketing.application.CampaignHistoryReader;
import java.util.List;
import java.util.ArrayList;
import java.util.Comparator;
import io.github.valuetodays.points.marketing.domain.Campaign;
import io.github.valuetodays.points.marketing.domain.CampaignConfig;
import io.github.valuetodays.points.marketing.domain.CampaignException;
import io.github.valuetodays.points.marketing.domain.CampaignOperation;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Activity-only append journal. Each update reserves exactly one version in a
 * SQLite write transaction, replays the committed prefix and appends one audited operation.
 */
public final class SqliteCampaignRepository implements CampaignRepository, CampaignHistoryReader {
    private final String url;

    public SqliteCampaignRepository(Path database) {
        url = "jdbc:sqlite:" + Objects.requireNonNull(database).toAbsolutePath();
        try (var connection = connect(); var statement = connection.createStatement()) {
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS marketing_campaign (
                        id TEXT PRIMARY KEY NOT NULL,
                        version INTEGER NOT NULL CHECK(version >= 0)
                    )
                    """);
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS marketing_campaign_operation (
                        campaign_id TEXT NOT NULL REFERENCES marketing_campaign(id),
                        op_version INTEGER NOT NULL CHECK(op_version > 0),
                        kind TEXT NOT NULL CHECK(kind IN ('SAVE_DRAFT','PUBLISH','PAUSE','RESUME','END')),
                        revision_number INTEGER NOT NULL CHECK(revision_number >= 0),
                        occurred_at TEXT NOT NULL,
                        operator TEXT NOT NULL,
                        reason TEXT NOT NULL,
                        event_type TEXT,
                        units INTEGER,
                        scale INTEGER,
                        starts_at TEXT,
                        ends_at TEXT,
                        PRIMARY KEY(campaign_id, op_version),
                        CHECK((kind = 'SAVE_DRAFT' AND scale IS NOT NULL)
                           OR (kind <> 'SAVE_DRAFT' AND event_type IS NULL AND units IS NULL
                               AND scale IS NULL AND starts_at IS NULL AND ends_at IS NULL))
                    )
                    """);
            ensureColumn(connection,"rule_json","TEXT");
            ensureColumn(connection,"frequency_json","TEXT");
            ensureColumn(connection,"reward_json","TEXT");
            ensureColumn(connection,"budget_maximum_units","INTEGER CHECK(budget_maximum_units IS NULL OR "
                    + "(kind = 'SAVE_DRAFT' AND typeof(budget_maximum_units) = 'integer'))");
        } catch (SQLException ex) {
            throw storageFailure(ex);
        }
    }

    /** Serialize additive migration so independent repository instances can start concurrently. */
    private static void ensureColumn(Connection connection,String column,String declaration) throws SQLException {
        if (hasColumn(connection,column)) {
            return;
        }
        try (var statement = connection.createStatement()) {
            statement.execute("BEGIN IMMEDIATE");
            try {
                if (!hasColumn(connection,column)) {
                    statement.executeUpdate("ALTER TABLE marketing_campaign_operation ADD COLUMN " + column + " " + declaration);
                }
                statement.execute("COMMIT");
            } catch (SQLException | RuntimeException | Error ex) {
                try {
                    statement.execute("ROLLBACK");
                } catch (SQLException rollbackFailure) {
                    ex.addSuppressed(rollbackFailure);
                }
                throw ex;
            }
        }
    }

    private static boolean hasColumn(Connection connection,String column) throws SQLException {
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("PRAGMA table_info(marketing_campaign_operation)")) {
            while (rows.next()) {
                if (rows.getString("name").equals(column)) {
                    return true;
                }
            }
            return false;
        }
    }

    private record CampaignHead(String id, long version) {}

    @Override
    public List<Campaign> loadAll() {
        try (var connection = connect()) {
            connection.setAutoCommit(false);
            try {
                var result = loadAllInTransaction(connection);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException | Error ex) {
                rollback(connection, ex);
                throw ex;
            }
        } catch (SQLException ex) {
            throw storageFailure(ex);
        }
    }

    /** Read every header and its operations on the same transaction snapshot.
     * Package internal so the later atomic intake can reuse the transaction.
     */
    static Optional<Campaign> findInTransaction(Connection connection,String campaignId) throws SQLException {
        new Campaign(campaignId);
        Long version=currentVersion(connection,campaignId);
        return version==null?Optional.empty():Optional.of(replay(connection,campaignId,version));
    }

    static List<Campaign> loadAllInTransaction(Connection connection) throws SQLException {
        var heads = new ArrayList<CampaignHead>();
        try (var statement = connection.prepareStatement("SELECT id, version FROM marketing_campaign");
             var rows = statement.executeQuery()) {
            while (rows.next()) {
                heads.add(new CampaignHead(rows.getString(1), rows.getLong(2)));
            }
        }
        heads.sort(Comparator.comparing(CampaignHead::id));
        var campaigns = new ArrayList<Campaign>();
        for (var head : heads) {
            campaigns.add(replay(connection, head.id(), head.version()));
        }
        return List.copyOf(campaigns);
    }

    @Override
    public void create(String campaignId) {
        new Campaign(campaignId);
        try (var connection = connect();
             var statement = connection.prepareStatement("""
                 INSERT INTO marketing_campaign(id, version) VALUES (?, 0)
                 ON CONFLICT(id) DO NOTHING
                 """)) {
            statement.setString(1, campaignId);
            if (statement.executeUpdate() != 1) {
                throw new CampaignException("CAMPAIGN_EXISTS");
            }
        } catch (SQLException ex) {
            throw storageFailure(ex);
        }
    }

    @Override
    public <T> T createWithOperation(String campaignId, Function<Campaign, T> operation) {
        var campaign = new Campaign(campaignId);
        Objects.requireNonNull(operation);
        try (var connection = connect()) {
            connection.setAutoCommit(false);
            try {
                try (var statement = connection.prepareStatement("""
                        INSERT INTO marketing_campaign(id, version) VALUES (?, 1)
                        ON CONFLICT(id) DO NOTHING
                        """)) {
                    statement.setString(1, campaignId);
                    if (statement.executeUpdate() != 1) {
                        throw new CampaignException("CAMPAIGN_EXISTS");
                    }
                }
                T result = applyAndAppend(connection, campaign, 1, operation);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException | Error ex) {
                rollback(connection, ex);
                throw ex;
            }
        } catch (SQLException ex) {
            throw storageFailure(ex);
        }
    }

    @Override
    public Optional<Campaign> find(String campaignId) {
        new Campaign(campaignId);
        try (var connection = connect()) {
            connection.setAutoCommit(false);
            try {
                Long version = currentVersion(connection, campaignId);
                Optional<Campaign> result = version == null ? Optional.empty()
                        : Optional.of(replay(connection, campaignId, version));
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException | Error ex) {
                rollback(connection, ex);
                throw ex;
            }
        } catch (SQLException ex) {
            throw storageFailure(ex);
        }
    }

    @Override
    public <T> T change(String campaignId, long expectedVersion, Function<Campaign, T> operation) {
        new Campaign(campaignId);
        Objects.requireNonNull(operation);
        if (expectedVersion < 0 || expectedVersion == Long.MAX_VALUE) {
            throw new CampaignException("VERSION_CONFLICT");
        }
        long next = expectedVersion + 1;
        try (var connection = connect()) {
            connection.setAutoCommit(false);
            try {
                try (var statement = connection.prepareStatement("""
                        UPDATE marketing_campaign SET version = ? WHERE id = ? AND version = ?
                        """)) {
                    statement.setLong(1, next);
                    statement.setString(2, campaignId);
                    statement.setLong(3, expectedVersion);
                    if (statement.executeUpdate() != 1) {
                        throw new CampaignException(currentVersion(connection, campaignId) == null
                                ? "CAMPAIGN_NOT_FOUND" : "VERSION_CONFLICT");
                    }
                }
                var campaign = replay(connection, campaignId, expectedVersion);
                T result = applyAndAppend(connection, campaign, next, operation);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException | Error ex) {
                rollback(connection, ex);
                throw ex;
            }
        } catch (SQLException ex) {
            throw storageFailure(ex);
        }
    }

    private static <T> T applyAndAppend(Connection connection, Campaign campaign, long next,
                                        Function<Campaign, T> operation) throws SQLException {
        T result = operation.apply(campaign);
        var operations = campaign.operations();
        if (campaign.version() != next || operations.size() != next
                || operations.getLast().version() != next) {
            throw new CampaignException("INVALID_PERSISTED_OPERATION");
        }
        CampaignOperation last = operations.getLast();
        CampaignConfig draft = last.type() == CampaignOperation.Type.SAVE_DRAFT
                ? campaign.draft().orElseThrow() : null;
        if (last.type()==CampaignOperation.Type.PUBLISH) {
            SqliteRewardRepository.validatePublishedBudget(connection,campaign.id(),campaign.revisions().getLast().config());
        }
        append(connection, campaign.id(), last, draft);
        return result;
    }

    private Connection connect() throws SQLException {
        var connection = DriverManager.getConnection(url);
        try (var statement = connection.createStatement()) {
            statement.execute("PRAGMA busy_timeout = 10000");
            statement.execute("PRAGMA foreign_keys = ON");
            return connection;
        } catch (SQLException ex) {
            try {
                connection.close();
            } catch (SQLException closeFailure) {
                ex.addSuppressed(closeFailure);
            }
            throw ex;
        }
    }

    private static Long currentVersion(Connection connection, String id) throws SQLException {
        try (var statement = connection.prepareStatement("SELECT version FROM marketing_campaign WHERE id = ?")) {
            statement.setString(1, id);
            try (var rows = statement.executeQuery()) {
                return rows.next() ? rows.getLong(1) : null;
            }
        }
    }

    private static Campaign replay(Connection connection, String id, long version) throws SQLException {
        var campaign = new Campaign(id);
        try (var statement = connection.prepareStatement("""
                SELECT op_version, kind, revision_number, occurred_at, operator, reason,
                       event_type, units, scale, starts_at, ends_at, rule_json, frequency_json, reward_json, budget_maximum_units
                FROM marketing_campaign_operation WHERE campaign_id = ? ORDER BY op_version
                """)) {
            statement.setString(1, id);
            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    long opVersion = rows.getLong("op_version");
                    if (opVersion != campaign.version() + 1 || opVersion > version) {
                        throw new IllegalStateException("Inconsistent marketing operation sequence");
                    }
                    var operation = new CampaignOperation(CampaignOperation.Type.valueOf(rows.getString("kind")),
                            opVersion, rows.getLong("revision_number"), Instant.parse(rows.getString("occurred_at")),
                            rows.getString("operator"), rows.getString("reason"));
                    if (operation.type() != CampaignOperation.Type.SAVE_DRAFT && (rows.getString("rule_json") != null || rows.getString("frequency_json") != null || rows.getString("reward_json") != null || rows.getObject("budget_maximum_units") != null)) {
                        throw new IllegalStateException("Unexpected configuration on non-draft operation");
                    }
                    long expected = campaign.version();
                    switch (operation.type()) {
                        case SAVE_DRAFT -> campaign.saveDraft(readConfig(rows), expected, operation.at(),
                                operation.operator(), operation.reason());
                        case PUBLISH -> campaign.publish(expected, operation.at(), operation.operator(), operation.reason());
                        case PAUSE -> campaign.pause(expected, operation.at(), operation.operator(), operation.reason());
                        case RESUME -> campaign.resume(expected, operation.at(), operation.operator(), operation.reason());
                        case END -> campaign.end(expected, operation.at(), operation.operator(), operation.reason());
                    }
                    if (!operation.equals(campaign.operations().getLast())) {
                        throw new IllegalStateException("Inconsistent marketing operation audit");
                    }
                }
            } catch (RuntimeException ex) {
                throw new IllegalStateException("Invalid marketing campaign journal: " + id, ex);
            }
        }
        if (campaign.version() != version) {
            throw new IllegalStateException("Marketing version does not match journal: " + id);
        }
        return campaign;
    }

    private static CampaignConfig readConfig(ResultSet rows) throws SQLException {
        long units = rows.getLong("units");
        Long nullableUnits = rows.wasNull() ? null : units;
        int scale = rows.getInt("scale");
        if (rows.wasNull()) {
            throw new IllegalStateException("Missing draft scale");
        }
        var budget=rows.getObject("budget_maximum_units");
        if (budget!=null && !(budget instanceof Integer) && !(budget instanceof Long)) {
            throw new IllegalStateException("Invalid campaign budget journal");
        }
        Long maximum=budget==null?null:((Number) budget).longValue();
        var rule = CampaignRuleJson.decode(rows.getString("rule_json"));
        var reward=CampaignRewardJson.decode(rows.getString("reward_json"));
        return new CampaignConfig(rows.getString("event_type"), nullableUnits, scale,
                parseNullable(rows.getString("starts_at")), parseNullable(rows.getString("ends_at")),
                rule.schema(), rule.condition(), CampaignFrequencyJson.decode(rows.getString("frequency_json")),
                reward.policy(),reward.binding(),reward.settings(),maximum);
    }

    private static void append(Connection connection, String id, CampaignOperation operation, CampaignConfig draft) throws SQLException {
        try (var statement = connection.prepareStatement("""
                INSERT INTO marketing_campaign_operation(campaign_id, op_version, kind, revision_number,
                    occurred_at, operator, reason, event_type, units, scale, starts_at, ends_at, rule_json, frequency_json, reward_json, budget_maximum_units)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            statement.setString(1, id);
            statement.setLong(2, operation.version());
            statement.setString(3, operation.type().name());
            statement.setLong(4, operation.revision());
            statement.setString(5, operation.at().toString());
            statement.setString(6, operation.operator());
            statement.setString(7, operation.reason());
            statement.setString(8, draft == null ? null : draft.eventType());
            nullableLong(statement, 9, draft == null ? null : draft.fixedRewardUnits());
            if (draft == null) {
                statement.setNull(10, Types.INTEGER);
            } else {
                statement.setInt(10, draft.scale());
            }
            statement.setString(11, draft == null || draft.startsAt() == null ? null : draft.startsAt().toString());
            statement.setString(12, draft == null || draft.endsAt() == null ? null : draft.endsAt().toString());
            statement.setString(13, CampaignRuleJson.encode(draft));
            statement.setString(14, CampaignFrequencyJson.encode(draft));
            statement.setString(15, CampaignRewardJson.encode(draft));
            nullableLong(statement,16,draft==null?null:draft.budgetMaximumUnits());
            if (statement.executeUpdate() != 1) {
                throw new IllegalStateException("Marketing journal append did not insert exactly one row");
            }
        }
    }

    private static void nullableLong(PreparedStatement statement, int index, Long value) throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.BIGINT);
        } else {
            statement.setLong(index, value);
        }
    }

    private static Instant parseNullable(String value) {
        return value == null ? null : Instant.parse(value);
    }

    private static void rollback(Connection connection, Throwable failure) {
        try {
            connection.rollback();
        } catch (SQLException ex) {
            failure.addSuppressed(ex);
        }
    }

    private static IllegalStateException storageFailure(SQLException ex) {
        return new IllegalStateException("Marketing SQLite operation failed", ex);
    }
}
