package io.github.valuetodays.points.bootstrap;

import java.nio.file.Path;
import java.sql.DriverManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.assertThat;

class SqliteTransactionTest {
    @TempDir Path temp;

    @Test
    void rollbackIsVisibleAfterReopen() throws Exception {
        String url = "jdbc:sqlite:" + temp.resolve("rollback.db").toAbsolutePath();
        try (var c = DriverManager.getConnection(url); var statement = c.createStatement()) {
            statement.executeUpdate("CREATE TABLE probe (value INTEGER NOT NULL)");
            c.setAutoCommit(false);
            statement.executeUpdate("INSERT INTO probe VALUES (42)");
            c.rollback();
        }
        try (var c = DriverManager.getConnection(url);
             var statement = c.createStatement();
             var rows = statement.executeQuery("SELECT COUNT(*) FROM probe")) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getLong(1)).isZero();
        }
    }
}
