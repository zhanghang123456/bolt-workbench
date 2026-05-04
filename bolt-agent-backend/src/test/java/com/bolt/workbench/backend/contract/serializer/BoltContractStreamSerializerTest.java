package com.bolt.workbench.backend.contract.serializer;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.contract.dto.stream.AnnotationEventDto;
import com.bolt.workbench.backend.contract.dto.stream.ProgressEventDto;
import com.bolt.workbench.backend.contract.dto.stream.TokenEventDto;
import com.bolt.workbench.backend.contract.dto.stream.ToolResultEventDto;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BoltContractStreamSerializerTest {

    @Test
    void shouldSerializeTokenEventAsAiSdkTextPart() {
        BoltContractStreamSerializer serializer = new BoltContractStreamSerializer(
                new ObjectMapper().registerModule(new JavaTimeModule()));

        String payload = serializer.serialize(new TokenEventDto("trace-1", Instant.parse("2026-04-24T00:00:00Z"), "hello"));

        assertTrue(payload.startsWith("0:\"hello\""));
        assertTrue(payload.endsWith("\n"));
    }

    @Test
    void shouldSerializeProgressAsDataPartAndAnnotationAsMessageAnnotationPart() {
        BoltContractStreamSerializer serializer = new BoltContractStreamSerializer(
                new ObjectMapper().registerModule(new JavaTimeModule()));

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
        BoltContractStreamSerializer serializer = new BoltContractStreamSerializer(
                new ObjectMapper().registerModule(new JavaTimeModule()));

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
        BoltContractStreamSerializer serializer = new BoltContractStreamSerializer(
                new ObjectMapper().registerModule(new JavaTimeModule()));

        String payload = serializer.serialize(new ToolResultEventDto(
                "trace-1",
                Instant.parse("2026-04-24T00:00:00Z"),
                "call-123",
                Map.of("status", "ok")));

        assertTrue(payload.startsWith("a:{"));
        assertTrue(payload.contains("\"toolCallId\":\"call-123\""));
        assertTrue(payload.contains("\"result\":{\"status\":\"ok\"}"));
    }
}
