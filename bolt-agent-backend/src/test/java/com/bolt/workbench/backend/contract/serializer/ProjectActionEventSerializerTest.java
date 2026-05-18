package com.bolt.workbench.backend.contract.serializer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.contract.dto.stream.ProjectActionEventDto;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CredentialRedactor;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * ProjectAction v1 序列化合同测试：验证 BoltContractStreamSerializer 能正确输出 `2:` data part，
 * 按字段顺序包装必填项，并严格调用 CredentialRedactor.sanitize 清洗 payload 中的凭证。
 */
class ProjectActionEventSerializerTest {

    private static final Instant TS = Instant.parse("2026-04-24T00:00:00Z");
    private static final ObjectMapper JSON = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    void shouldSerializeArtifactOpenAsDataPartWithFixedShape() throws Exception {
        BoltContractStreamSerializer serializer = serializer();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("title", "Fake Replay");
        String line = serializer.serialize(new ProjectActionEventDto(
                "trace-1", TS, "run-1", "artifact-1", "artifact-1", 1, "artifact.open", payload));

        assertTrue(line.startsWith("2:["), "projectAction 必须走 `2:` data part");
        assertTrue(line.endsWith("]\n"), "事件必须被包装为单元素 JSON 数组并以换行结尾");

        JsonNode node = parseSingleElement(line);
        assertEquals("projectAction", node.get("type").asText());
        assertEquals(1, node.get("version").asInt());
        assertEquals("run-1", node.get("runId").asText());
        assertEquals("artifact-1", node.get("artifactId").asText());
        assertEquals("artifact-1", node.get("actionId").asText());
        assertEquals(1, node.get("sequence").asInt());
        assertEquals("artifact.open", node.get("event").asText());
        assertEquals("Fake Replay", node.get("payload").get("title").asText());
    }

    @Test
    void shouldRedactSensitiveKeysAndBearerTokensInsidePayload() throws Exception {
        BoltContractStreamSerializer serializer = serializer();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("command", "curl -H 'Authorization: Bearer sk-AAAA1111BBBB2222CCCC3333DDDD4444' https://api.example.com");
        payload.put("requiresApproval", true);
        payload.put("apiKey", "sk-XXXXYYYYZZZZ");
        String line = serializer.serialize(new ProjectActionEventDto(
                "trace-1", TS, "run-1", "artifact-1", "action-1", 7, "shell.action", payload));

        JsonNode payloadNode = parseSingleElement(line).get("payload");
        // sensitive key 被整体 redact
        assertEquals("[REDACTED]", payloadNode.get("apiKey").asText());
        // Bearer + sk- 片段被按正则清洗
        String redactedCommand = payloadNode.get("command").asText();
        assertTrue(redactedCommand.contains("[REDACTED]"), "凭证片段必须被替换");
        assertFalse(redactedCommand.contains("sk-AAAA1111BBBB2222CCCC3333DDDD4444"), "原始 sk- token 不能泄露");
        assertFalse(redactedCommand.contains("Bearer sk-"), "Bearer 前缀 + token 必须一起被脱敏");
        assertTrue(payloadNode.get("requiresApproval").asBoolean());
    }

    @Test
    void shouldSerializeAllEightEventTypesWithCorrectEventField() throws Exception {
        BoltContractStreamSerializer serializer = serializer();
        String[] eventNames = new String[] {
                "artifact.open",
                "artifact.close",
                "file.open",
                "file.delta",
                "file.close",
                "shell.action",
                "start.action",
                "action.error"
        };
        int sequence = 1;
        for (String name : eventNames) {
            String line = serializer.serialize(new ProjectActionEventDto(
                    "trace-1", TS, "run-1", "artifact-1", "action-1", sequence++, name, Map.of()));
            JsonNode node = parseSingleElement(line);
            assertEquals(name, node.get("event").asText(), "event 名须原封输出");
            assertEquals("projectAction", node.get("type").asText());
            assertEquals(1, node.get("version").asInt());
            assertTrue(node.has("payload"), "所有事件均须带 payload 字段以保证 schema 均衡");
        }
    }

    @Test
    void shouldFallThroughDefaultBranchOnlyWhenNotProjectAction() throws Exception {
        // 正常 projectAction 应走显式分支，序列化后 payload 顺序须为 type/version/runId/artifactId/actionId/sequence/event/payload。
        BoltContractStreamSerializer serializer = serializer();
        String line = serializer.serialize(new ProjectActionEventDto(
                "trace-1", TS, "run-1", "artifact-1", "action-1", 42, "file.delta",
                Map.of("contentDelta", "hello")));

        // 验证 JSON key 排序，避免后续变动破坏前端依赖。
        String body = line.substring("2:".length()).trim();
        // body 形状：[{"type":...,"payload":{...}}]
        int typeIdx = body.indexOf("\"type\"");
        int versionIdx = body.indexOf("\"version\"");
        int runIdx = body.indexOf("\"runId\"");
        int artifactIdx = body.indexOf("\"artifactId\"");
        int actionIdx = body.indexOf("\"actionId\"");
        int sequenceIdx = body.indexOf("\"sequence\"");
        int eventIdx = body.indexOf("\"event\"");
        int payloadIdx = body.indexOf("\"payload\"");
        assertTrue(typeIdx >= 0 && typeIdx < versionIdx);
        assertTrue(versionIdx < runIdx);
        assertTrue(runIdx < artifactIdx);
        assertTrue(artifactIdx < actionIdx);
        assertTrue(actionIdx < sequenceIdx);
        assertTrue(sequenceIdx < eventIdx);
        assertTrue(eventIdx < payloadIdx);
    }

    private BoltContractStreamSerializer serializer() {
        return new BoltContractStreamSerializer(JSON, new CredentialRedactor());
    }

    private JsonNode parseSingleElement(String line) throws Exception {
        assertTrue(line.startsWith("2:["));
        String json = line.substring("2:".length()).trim();
        JsonNode root = JSON.readTree(json);
        assertTrue(root.isArray(), "projectAction 序列化结果必须是单元数组");
        assertEquals(1, root.size(), "事件应被包装为单元素 JSON 数组");
        return root.get(0);
    }
}
