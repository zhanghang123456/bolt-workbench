package com.bolt.workbench.backend.modules.chat.application.react.toolresult;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSessionRegistry;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentStepStatus;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultAcceptResult;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultBatch;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultItem;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.chat.domain.role.ChatMessageRole;
import com.bolt.workbench.backend.modules.chat.infrastructure.state.InMemoryAgentRunSessionRegistry;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DefaultAgentToolResultIngestServiceTest {

    @Test
    void shouldAcceptToolResultsAndReturnCompletedStatus() {
        AgentRunSessionRegistry registry = new InMemoryAgentRunSessionRegistry();
        registry.create("run-1", 3).createStep(
                1,
                new ChatMessage("assistant-1", ChatMessageRole.ASSISTANT, "plan", List.of(), List.of(), List.of(), Map.of()),
                List.of(),
                Set.of("tool-1"),
                "run-1-step-1-tools-tool-1");
        registry.find("run-1").orElseThrow().waitForToolResults(1);
        DefaultAgentToolResultIngestService service = new DefaultAgentToolResultIngestService(registry);

        AgentToolResultAcceptResult result = service.ingest(AgentToolResultSubmitCommand.builder()
                .runId("run-1")
                .toolResultBatch(AgentToolResultBatch.builder()
                        .stepIndex(1)
                        .submissionId("run-1-step-1-tools-tool-1")
                        .toolResults(List.of(AgentToolResultItem.builder()
                                .toolCallId("tool-1")
                                .status("success")
                                .build()))
                        .build())
                .build());

        assertFalse(result.isDuplicate());
        assertEquals(AgentStepStatus.COMPLETED, result.getStepStatus());
    }

    @Test
    void shouldReturnDuplicateWhenToolResultsReplayed() {
        AgentRunSessionRegistry registry = new InMemoryAgentRunSessionRegistry();
        registry.create("run-1", 3).createStep(
                1,
                new ChatMessage("assistant-1", ChatMessageRole.ASSISTANT, "plan", List.of(), List.of(), List.of(), Map.of()),
                List.of(),
                Set.of("tool-1"),
                "run-1-step-1-tools-tool-1");
        registry.find("run-1").orElseThrow().waitForToolResults(1);
        DefaultAgentToolResultIngestService service = new DefaultAgentToolResultIngestService(registry);
        AgentToolResultSubmitCommand command = AgentToolResultSubmitCommand.builder()
                .runId("run-1")
                .toolResultBatch(AgentToolResultBatch.builder()
                        .stepIndex(1)
                        .submissionId("run-1-step-1-tools-tool-1")
                        .toolResults(List.of(AgentToolResultItem.builder()
                                .toolCallId("tool-1")
                                .status("success")
                                .build()))
                        .build())
                .build();

        service.ingest(command);
        AgentToolResultAcceptResult duplicate = service.ingest(command);

        assertTrue(duplicate.isDuplicate());
        assertEquals(AgentStepStatus.COMPLETED, duplicate.getStepStatus());
    }
}
