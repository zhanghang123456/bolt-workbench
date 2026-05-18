package com.bolt.workbench.backend.contract.serializer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.contract.dto.stream.AnnotationEventDto;
import com.bolt.workbench.backend.contract.dto.stream.ProjectActionEventDto;
import com.bolt.workbench.backend.contract.dto.stream.ProgressEventDto;
import com.bolt.workbench.backend.contract.dto.stream.TokenEventDto;
import com.bolt.workbench.backend.contract.dto.stream.ToolResultEventDto;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CredentialRedactor;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BoltContractStreamSerializerTest {

    @Test
    void shouldSerializeTokenEventAsAiSdkTextPart() {
        BoltContractStreamSerializer serializer = serializer();

        String payload = serializer.serialize(new TokenEventDto("trace-1", Instant.parse("2026-04-24T00:00:00Z"), "hello"));

        assertTrue(payload.startsWith("0:\"hello\""));
        assertTrue(payload.endsWith("\n"));
    }

    @Test
    void shouldSerializeProgressAsDataPartAndAnnotationAsMessageAnnotationPart() {
        BoltContractStreamSerializer serializer = serializer();

        String progressPayload = serializer.serialize(new ProgressEventDto(
                "trace-1",
                Instant.parse("2026-04-24T00:00:00Z"),
                "summary",
                "Analysing Request",
                1));
        String annotationPayload = serializer.serialize(new AnnotationEventDto(
                "trace-1",
                Instant.parse("2026-04-24T00:00:00Z"),
                "chatSummary",
                Map.of("summary", "hello", "chatId", "message-1")));

        assertTrue(progressPayload.startsWith("2:["));
        assertTrue(progressPayload.contains("\"type\":\"progress\""));
        assertTrue(annotationPayload.startsWith("8:["));
        assertTrue(annotationPayload.contains("\"type\":\"chatSummary\""));
    }

    @Test
    void shouldSerializeChatRunMetadataAsIgnorableMessageAnnotation() {
        BoltContractStreamSerializer serializer = serializer();

        String payload = serializer.serialize(new AnnotationEventDto(
                "trace-1",
                Instant.parse("2026-04-24T00:00:00Z"),
                "chatRun",
                Map.of(
                        "conversationId", "101",
                        "runId", "301",
                        "requestMessageId", "201",
                        "assistantMessageId", "401")));

        assertTrue(payload.startsWith("8:["));
        assertTrue(payload.contains("\"type\":\"chatRun\""));
        assertTrue(payload.contains("\"conversationId\":\"101\""));
        assertTrue(payload.contains("\"runId\":\"301\""));
        assertTrue(payload.contains("\"requestMessageId\":\"201\""));
        assertTrue(payload.contains("\"assistantMessageId\":\"401\""));
    }

    @Test
    void shouldSerializeToolResultAsAiSdkToolResultPart() {
        BoltContractStreamSerializer serializer = serializer();

        String payload = serializer.serialize(new ToolResultEventDto(
                "trace-1",
                Instant.parse("2026-04-24T00:00:00Z"),
                "call-123",
                Map.of("status", "ok")));

        assertTrue(payload.startsWith("a:{"));
        assertTrue(payload.contains("\"toolCallId\":\"call-123\""));
        assertTrue(payload.contains("\"result\":{\"status\":\"ok\"}"));
    }

    @Test
    void shouldRedactSecretsInProjectActionFileDeltaPayload() {
        // 负面用例：file.delta 的 contentDelta 内若混入凭证（如 OpenAI sk- key、Bearer 头、apiKey 字段），
        // BoltContractStreamSerializer 必须经 CredentialRedactor 整体清洗后再写入 `2:` data part。
        BoltContractStreamSerializer serializer = serializer();
        String leakedKey = "sk-FAKEKEYABCD1234EFGH5678";

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("path", "src/secret.ts");
        payload.put("contentDelta", "export const API_KEY = \"" + leakedKey + "\";\n");
        payload.put("apiKey", leakedKey);

        String line = serializer.serialize(new ProjectActionEventDto(
                "trace-1",
                Instant.parse("2026-04-24T00:00:00Z"),
                "run-1",
                "artifact-1",
                "action-1",
                3,
                "file.delta",
                payload));

        // 1) 序列化结果必须不再含有原始凭证。
        assertFalse(line.contains(leakedKey), "file.delta 序列化结果不得泄露原始 sk- 凭证");
        // 2) 必须出现 [REDACTED] 占位（contentDelta 中的内联凭证 + sensitive key 整体覆盖均会触发）。
        assertTrue(line.contains("[REDACTED]"), "凭证必须替换为 [REDACTED] 占位");
        // 3) 仍然走标准 `2:` data part 且字段顺序未被破坏。
        assertTrue(line.startsWith("2:["), "projectAction 必须走 `2:` data part");
        assertTrue(line.contains("\"event\":\"file.delta\""), "event 字段必须原样保留为 file.delta");
        assertTrue(line.contains("\"path\":\"src/secret.ts\""), "非敏感字段不应被误改");
    }

    private BoltContractStreamSerializer serializer() {
        return new BoltContractStreamSerializer(
                new ObjectMapper().registerModule(new JavaTimeModule()),
                new CredentialRedactor());
    }
}
