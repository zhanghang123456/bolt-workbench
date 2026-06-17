package com.bolt.workbench.backend.modules.chat.application.react.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.PendingToolCommandRegistry;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolResultIngestResult;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolResultIngestStatus;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolRpcDispatchedCommand;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolRpcFinalCommand;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.chat.domain.role.ChatMessageRole;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AgentRunSessionTest {

    @Test
    void shouldUseFourStateOnlyDuringToolRpcFlow() {
        AgentRunSession session = new AgentRunSession("run-1", 3);
        PendingToolCommandRegistry pendingRegistry = new PendingToolCommandRegistry("run-1");
        ToolRpcDispatchedCommand command = command("run-1:step_1:tool-1:attempt_1", "tool-1");
        pendingRegistry.registerStep(1, List.of(command));
        session.createStep(1, assistantToolCallMessage(), List.of(), Set.of("tool-1"), List.of(command.getCommandId()), pendingRegistry);

        assertEquals(AgentStepStatus.CREATED, session.getStep(1).getStatus());

        session.waitForToolResults(1);
        assertEquals(AgentStepStatus.WAITING_FOR_OBSERVATION, session.getStep(1).getStatus());

        ToolResultIngestResult acceptResult = session.acceptToolRpcFinalCommand(finalSuccess(command));

        assertEquals(ToolResultIngestStatus.COMPLETED, acceptResult.getStatus());
        assertEquals(AgentStepStatus.COMPLETED, session.getStep(1).getStatus());
        assertEquals(List.of(command.getCommandId()), session.getStep(1).getToolResultBatch().getFinalCommandIds());
    }

    @Test
    void shouldReturnDuplicateAndLateForRepeatedAndTerminalMessages() {
        AgentRunSession session = new AgentRunSession("run-1", 3);
        PendingToolCommandRegistry pendingRegistry = new PendingToolCommandRegistry("run-1");
        ToolRpcDispatchedCommand command = command("run-1:step_1:tool-1:attempt_1", "tool-1");
        pendingRegistry.registerStep(1, List.of(command));
        session.createStep(1, assistantToolCallMessage(), List.of(), Set.of("tool-1"), List.of(command.getCommandId()), pendingRegistry);
        session.waitForToolResults(1);

        ToolResultIngestResult first = session.acceptToolRpcFinalCommand(finalSuccess(command));
        ToolResultIngestResult second = session.acceptToolRpcFinalCommand(finalSuccess(command));

        assertEquals(ToolResultIngestStatus.COMPLETED, first.getStatus());
        assertEquals(ToolResultIngestStatus.DUPLICATE, second.getStatus());

        session.completeRun(AgentStopReason.ASSISTANT_FINAL);
        ToolResultIngestResult late = session.acceptToolRpcFinalCommand(ToolRpcFinalCommand.builder()
                .commandId(command.getCommandId())
                .runId("run-1")
                .stepIndex(1)
                .toolCallId("tool-1")
                .toolName("project_write_file")
                .toolResult(result(command, "error"))
                .source(ToolRpcFinalCommand.Source.ACTUAL)
                .build());
        assertEquals(ToolResultIngestStatus.DUPLICATE, late.getStatus());
    }

    @Test
    void shouldFailCurrentStepUsingFailedStatusOnly() {
        AgentRunSession session = new AgentRunSession("run-1", 3);
        session.createStep(1, assistantToolCallMessage(), List.of(), Set.of(), List.of(), null);

        session.failRun(1, AgentStopReason.RUNTIME_ERROR, "runtime_error", "boom");

        assertEquals(AgentStepStatus.FAILED, session.getStep(1).getStatus());
        assertEquals(AgentStopReason.RUNTIME_ERROR, session.getRunState().getStopReason());
    }

    private ChatMessage assistantToolCallMessage() {
        return new ChatMessage("assistant-1", ChatMessageRole.ASSISTANT, "plan", List.of(), List.of(), List.of(), java.util.Map.of());
    }

    private ToolRpcDispatchedCommand command(String commandId, String toolCallId) {
        return ToolRpcDispatchedCommand.builder()
                .commandId(commandId)
                .runId("run-1")
                .stepIndex(1)
                .toolCallId(toolCallId)
                .toolName("project_write_file")
                .arguments(Map.of("filePath", "src/App.tsx"))
                .deadlineMs(30_000L)
                .attempt(1)
                .build();
    }

    private ToolRpcFinalCommand finalSuccess(ToolRpcDispatchedCommand command) {
        return ToolRpcFinalCommand.builder()
                .commandId(command.getCommandId())
                .runId(command.getRunId())
                .stepIndex(command.getStepIndex())
                .toolCallId(command.getToolCallId())
                .toolName(command.getToolName())
                .toolResult(result(command, "success"))
                .source(ToolRpcFinalCommand.Source.ACTUAL)
                .build();
    }

    private AgentToolResultItem result(ToolRpcDispatchedCommand command, String status) {
        return AgentToolResultItem.builder()
                .commandId(command.getCommandId())
                .runId(command.getRunId())
                .stepIndex(command.getStepIndex())
                .toolCallId(command.getToolCallId())
                .toolName(command.getToolName())
                .status(status)
                .summary(status)
                .build();
    }
}
