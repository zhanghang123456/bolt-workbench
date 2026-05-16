package com.bolt.workbench.backend.modules.chat.contract.serializer;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.contract.dto.stream.DoneEventDto;
import com.bolt.workbench.backend.contract.dto.stream.ProgressEventDto;
import com.bolt.workbench.backend.contract.dto.stream.TokenEventDto;
import com.bolt.workbench.backend.contract.dto.stream.UsageEventDto;
import com.bolt.workbench.backend.contract.serializer.BoltContractStreamSerializer;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CredentialRedactor;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class ChatFakeStreamSerializerTest {

    /**
     * 校验 fake stream 所需的 progress、token、usage、done 都能落到旧协议 writer 可消费格式。
     */
    @Test
    void shouldSerializeFakeReplayEventsToLegacyWireFormat() {
        BoltContractStreamSerializer serializer = new BoltContractStreamSerializer(
                new ObjectMapper().registerModule(new JavaTimeModule()),
                new CredentialRedactor());

        String progressStarted = serializer.serialize(new ProgressEventDto(
                "trace-fake",
                Instant.parse("2026-05-02T00:00:00Z"),
                "response",
                "in-progress",
                "Generating Response",
                5));
        String artifactToken = serializer.serialize(new TokenEventDto(
                "trace-fake",
                Instant.parse("2026-05-02T00:00:00Z"),
                "<boltArtifact id=\"fake-artifact\">"));
        String usage = serializer.serialize(new UsageEventDto(
                "trace-fake",
                Instant.parse("2026-05-02T00:00:00Z"),
                24,
                42,
                66));
        String progressCompleted = serializer.serialize(new ProgressEventDto(
                "trace-fake",
                Instant.parse("2026-05-02T00:00:00Z"),
                "response",
                "complete",
                "Response Generated",
                6));
        String done = serializer.serialize(new DoneEventDto(
                "trace-fake",
                Instant.parse("2026-05-02T00:00:00Z"),
                "stop",
                24,
                42,
                66));

        assertTrue(progressStarted.startsWith("2:["));
        assertTrue(progressStarted.contains("\"label\":\"response\""));
        assertTrue(progressStarted.contains("\"status\":\"in-progress\""));
        assertTrue(progressStarted.contains("\"order\":5"));
        assertTrue(artifactToken.startsWith("0:\"<boltArtifact"));
        assertTrue(usage.startsWith("8:["));
        assertTrue(usage.contains("\"type\":\"usage\""));
        assertTrue(usage.contains("\"totalTokens\":66"));
        assertTrue(progressCompleted.contains("\"status\":\"complete\""));
        assertTrue(progressCompleted.contains("\"order\":6"));
        assertTrue(done.startsWith("d:{"));
        assertTrue(done.contains("\"finishReason\":\"stop\""));
        assertTrue(done.contains("\"usage\":{"));
        assertTrue(done.contains("\"promptTokens\":24"));
        assertTrue(done.contains("\"completionTokens\":42"));
        assertTrue(done.contains("\"totalTokens\":66"));
    }
}
