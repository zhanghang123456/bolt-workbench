package com.bolt.workbench.backend.modules.chat.application.react.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.chat.domain.role.ChatMessageRole;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AgentRunSessionTest {

    @Test
    void shouldUseFourStateOnlyDuringToolResultFlow() {
        AgentRunSession session = new AgentRunSession("run-1", 3);
        session.createStep(1, assistantToolCallMessage(), List.of(), Set.of("tool-1"), "run-1-step-1-tools-tool-1");

        assertEquals(AgentStepStatus.CREATED, session.getStep(1).getStatus());

        session.waitForToolResults(1);
        assertEquals(AgentStepStatus.WAITING_FOR_OBSERVATION, session.getStep(1).getStatus());

        AgentToolResultAcceptResult acceptResult = session.acceptToolResults(
                AgentToolResultBatch.builder()
                        .stepIndex(1)
                        .submissionId("run-1-step-1-tools-tool-1")
                        .toolResults(List.of(AgentToolResultItem.builder()
                                .toolCallId("tool-1")
                                .status("success")
                                .build()))
                        .build());

        assertFalse(acceptResult.isDuplicate());
        assertEquals(AgentStepStatus.COMPLETED, session.getStep(1).getStatus());
    }

    @Test
    void shouldDeduplicateToolResultsByRunStepAndSubmissionId() {
        AgentRunSession session = new AgentRunSession("run-1", 3);
        session.createStep(1, assistantToolCallMessage(), List.of(), Set.of("tool-1"), "run-1-step-1-tools-tool-1");
        session.waitForToolResults(1);

        AgentToolResultBatch batch = AgentToolResultBatch.builder()
                .stepIndex(1)
                .submissionId("run-1-step-1-tools-tool-1")
                .toolResults(List.of(AgentToolResultItem.builder()
                        .toolCallId("tool-1")
                        .status("success")
                        .build()))
                .build();

        AgentToolResultAcceptResult first = session.acceptToolResults(batch);
        AgentToolResultAcceptResult second = session.acceptToolResults(batch);

        assertFalse(first.isDuplicate());
        assertTrue(second.isDuplicate());
        assertEquals(AgentStepStatus.COMPLETED, second.getStepStatus());
    }

    @Test
    void shouldFailCurrentStepUsingFailedStatusOnly() {
        AgentRunSession session = new AgentRunSession("run-1", 3);
        session.createStep(1, assistantToolCallMessage(), List.of(), Set.of(), null);

        session.failRun(1, AgentStopReason.RUNTIME_ERROR, "runtime_error", "boom");

        assertEquals(AgentStepStatus.FAILED, session.getStep(1).getStatus());
        assertEquals(AgentStopReason.RUNTIME_ERROR, session.getRunState().getStopReason());
    }

    private ChatMessage assistantToolCallMessage() {
        return new ChatMessage("assistant-1", ChatMessageRole.ASSISTANT, "plan", List.of(), List.of(), List.of(), java.util.Map.of());
    }
}
