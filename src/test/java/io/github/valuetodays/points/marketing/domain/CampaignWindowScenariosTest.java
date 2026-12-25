package io.github.valuetodays.points.marketing.domain;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class CampaignWindowScenariosTest {
    static Stream<Path> scenarios() throws Exception {
        try (var files = Files.list(Path.of("scenarios/marketing"))) {
            List<Path> paths = files.filter(p -> p.getFileName().toString().startsWith("campaign-window-"))
                    .sorted().toList();
            assertFalse(paths.isEmpty());
            return paths.stream();
        }
    }

    @ParameterizedTest
    @MethodSource("scenarios")
    void window(Path path) throws Exception {
        JsonNode scenario = JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .build().readTree(path.toFile());
        assertEquals(1, scenario.required("schemaVersion").intValue());
        assertEquals("campaign.window", scenario.required("when").required("action").textValue());
        var given = scenario.required("given");
        var config = new CampaignConfig("registration.completed", 100L, 0,
                Instant.parse(given.required("startsAt").textValue()),
                Instant.parse(given.required("endsAt").textValue()));
        Instant publishedAt = Instant.parse(given.required("publishedAt").textValue());
        var campaign = new Campaign(scenario.required("id").textValue());
        campaign.saveDraft(config, 0, publishedAt);
        campaign.publish(1, publishedAt, "operator-a", "scenario");
        Instant at = Instant.parse(given.required("queryAt").textValue());
        assertEquals(scenario.required("then").required("status").textValue(), campaign.statusAt(at).name());
        assertEquals(scenario.required("then").required("publishedRevision").booleanValue(),
                campaign.revisionAt(at).isPresent());
    }
}
