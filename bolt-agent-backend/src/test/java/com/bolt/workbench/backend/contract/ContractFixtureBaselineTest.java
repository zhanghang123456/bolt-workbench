package com.bolt.workbench.backend.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * 冻结 chat stream contract fixture 的最低可读性，后续 T03/T07 再接入真实 parser 断言。
 */
class ContractFixtureBaselineTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> V2_EVENTS = Set.of(
            "run.started",
            "run.completed",
            "run.failed",
            "message.delta",
            "message.completed",
            "tool.call.started",
            "tool.call.delta",
            "tool.call.completed",
            "project.action.artifact.opened",
            "project.action.file.opened",
            "project.action.file.delta",
            "project.action.file.closed",
            "project.action.command.requested");

    /** legacy fixture 必须保留当前 Vercel AI Data Stream 前缀行为，作为 T08 清理前的回归基线。 */
    @Test
    void shouldFreezeLegacyDataStreamFixture() throws IOException {
        String body = readResource("contracts/bolt-chat-legacy/basic.data-stream");

        assertTrue(body.contains("0:\"Hello\""));
        assertTrue(body.contains("2:[{\"type\":\"progress\""));
        assertTrue(body.contains("8:[{\"type\":\"chatRun\""));
        assertTrue(body.contains("\"type\":\"projectAction\""));
        assertTrue(body.contains("d:{\"finishReason\":\"stop\""));
    }

    /** v2 fixture 使用标准化 JSONL 行，不得混入 legacy 前缀、raw provider chunk 或敏感字段。 */
    @Test
    void shouldLoadAllV2JsonlFixturesWithSafeContractShape() throws Exception {
        Path fixtureDir = resourceDir("contracts/bolt-chat-stream-v2");

        try (Stream<Path> files = Files.list(fixtureDir)) {
            Path[] jsonlFiles = files
                    .filter(path -> path.getFileName().toString().endsWith(".jsonl"))
                    .sorted()
                    .toArray(Path[]::new);

            assertTrue(jsonlFiles.length > 0, "v2 contract fixture directory must contain jsonl samples");
            List<String> fixtureNames = Stream.of(jsonlFiles)
                    .map(path -> path.getFileName().toString())
                    .toList();
            assertTrue(fixtureNames.contains("smoke.jsonl"), "smoke v2 fixture must exist");
            for (Path jsonl : jsonlFiles) {
                assertValidJsonlFixture(jsonl);
            }
        }
    }

    private void assertValidJsonlFixture(Path jsonl) throws IOException {
        int lineNo = 0;
        for (String line : Files.readAllLines(jsonl, StandardCharsets.UTF_8)) {
            lineNo++;
            assertFalse(line.isBlank(), jsonl + " line " + lineNo + " must not be blank");
            assertFalse(line.startsWith("0:"));
            assertFalse(line.startsWith("2:"));
            assertFalse(line.startsWith("8:"));
            assertFalse(line.startsWith("d:"));
            assertFalse(line.contains("apiKey"));
            assertFalse(line.contains("argumentsDelta"));
            assertFalse(line.contains("reasoning_content"));

            JsonNode root = JSON.readTree(line);
            String event = root.path("event").asText();
            JsonNode data = root.path("data");
            assertTrue(V2_EVENTS.contains(event) || event.startsWith("debug."), "unknown fixture event must be debug.*");
            assertEquals(2, data.path("protocolVersion").asInt(), "protocolVersion must be fixed to v2");
            assertTrue(data.hasNonNull("traceId"), "traceId is required for fixture correlation");
        }
    }

    private String readResource(String resource) throws IOException {
        try (var in = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(in, resource + " must exist");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private Path resourceDir(String resource) throws URISyntaxException {
        URL url = getClass().getClassLoader().getResource(resource);
        assertNotNull(url, resource + " must exist");
        return Path.of(url.toURI());
    }
}
