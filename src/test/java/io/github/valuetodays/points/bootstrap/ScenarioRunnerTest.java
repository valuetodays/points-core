package io.github.valuetodays.points.bootstrap;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ScenarioRunnerTest {
    @TempDir Path temp;

    private static String fixture(String id, String action, long expected) {
        return """
                {"schemaVersion":1,"id":"%s","description":"fixture",
                "given":{"value":42},"when":{"action":"%s"},"then":{"value":%d}}
                """.formatted(id, action, expected);
    }

    @TestFactory
    Stream<DynamicTest> scenarios() throws Exception {
        return ScenarioRunner.load(Path.of("scenarios")).stream().map(s ->
                DynamicTest.dynamicTest(s.id(), () -> ScenarioRunner.execute(s, Files.createTempFile(temp, "scenario-", ".db"))));
    }

    @Test
    void rejectsDuplicateId() throws Exception {
        Path root = Files.createDirectory(temp.resolve("duplicate"));
        Files.writeString(root.resolve("a.json"), fixture("same", "bootstrap.sqliteRoundTrip", 42));
        Files.writeString(root.resolve("b.json"), fixture("same", "bootstrap.sqliteRoundTrip", 42));
        assertThrows(IllegalArgumentException.class, () -> ScenarioRunner.load(root));
    }

    @Test
    void rejectsDuplicateKey() {
        assertThrows(java.io.IOException.class, () -> ScenarioRunner.parse(
                fixture("same", "bootstrap.sqliteRoundTrip", 42).replace("\"schemaVersion\":1", "\"schemaVersion\":1,\"schemaVersion\":1")));
    }

    @Test
    void rejectsUnknownAction() throws Exception {
        var scenario = ScenarioRunner.parse(fixture("unknown", "unknown.action", 42));
        assertThrows(IllegalArgumentException.class, () -> ScenarioRunner.execute(scenario, temp.resolve("unknown.db")));
    }

    @Test
    void wrongExpectationActuallyFails() throws Exception {
        var scenario = ScenarioRunner.parse(fixture("wrong", "bootstrap.sqliteRoundTrip", 43));
        assertThrows(AssertionError.class, () -> ScenarioRunner.execute(scenario, temp.resolve("wrong.db")));
    }

    @Test
    void rejectsEmptyDirectory() throws Exception {
        Path root = Files.createDirectory(temp.resolve("empty"));
        assertThrows(IllegalArgumentException.class, () -> ScenarioRunner.load(root));
    }

    @Test
    void rejectsUnknownTopLevelField() {
        assertThrows(IllegalArgumentException.class, () -> ScenarioRunner.parse(
                fixture("bad", "bootstrap.sqliteRoundTrip", 42).replace("\"schemaVersion\":1", "\"schemaVersion\":1,\"extra\":true")));
    }
}
