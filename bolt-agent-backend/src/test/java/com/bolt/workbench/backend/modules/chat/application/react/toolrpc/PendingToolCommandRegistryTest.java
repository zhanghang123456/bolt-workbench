package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultItem;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PendingToolCommandRegistryTest {

    @Test
    void shouldCompleteOnlyAfterAllCommandsFinal() {
        PendingToolCommandRegistry registry = new PendingToolCommandRegistry("run-1");
        ToolRpcDispatchedCommand write = command("run-1:step_1:call_write:attempt_1", "call_write", "project_write_file");
        ToolRpcDispatchedCommand cmd = command("run-1:step_1:call_cmd:attempt_1", "call_cmd", "project_run_command");
        registry.registerStep(1, List.of(write, cmd));

        ToolResultIngestResult first = registry.accept(finalSuccess(write));
        ToolResultIngestResult second = registry.accept(finalSuccess(cmd));

        assertEquals(ToolResultIngestStatus.PENDING, first.getStatus());
        assertEquals(ToolResultIngestStatus.COMPLETED, second.getStatus());
        assertNotNull(second.getCompletedBatch());
        assertEquals(List.of("call_write", "call_cmd"), second.getCompletedBatch().getExpectedToolCallIds());
    }

    @Test
    void shouldTreatRepeatedResultAsDuplicate() {
        PendingToolCommandRegistry registry = new PendingToolCommandRegistry("run-1");
        ToolRpcDispatchedCommand write = command("run-1:step_1:call_write:attempt_1", "call_write", "project_write_file");
        registry.registerStep(1, List.of(write));

        ToolResultIngestResult first = registry.accept(finalSuccess(write));
        ToolResultIngestResult second = registry.accept(finalSuccess(write));

        assertEquals(ToolResultIngestStatus.COMPLETED, first.getStatus());
        assertEquals(ToolResultIngestStatus.DUPLICATE, second.getStatus());
    }

    @Test
    void shouldTreatLateResultAfterTimeoutAsLate() {
        PendingToolCommandRegistry registry = new PendingToolCommandRegistry("run-1");
        ToolRpcDispatchedCommand write = command("run-1:step_1:call_write:attempt_1", "call_write", "project_write_file");
        registry.registerStep(1, List.of(write));

        ToolResultIngestResult timeout = registry.accept(ToolRpcFinalCommand.builder()
                .commandId(write.getCommandId())
                .runId(write.getRunId())
                .stepIndex(write.getStepIndex())
                .toolCallId(write.getToolCallId())
                .toolName(write.getToolName())
                .toolResult(result(write, "timed_out", "timeout"))
                .source(ToolRpcFinalCommand.Source.TIMED_OUT)
                .build());
        ToolResultIngestResult late = registry.accept(finalSuccess(write));

        assertEquals(ToolResultIngestStatus.COMPLETED, timeout.getStatus());
        assertEquals(ToolResultIngestStatus.LATE, late.getStatus());
    }

    @Test
    void shouldTreatLateResultAfterDisconnectAsLate() {
        PendingToolCommandRegistry registry = new PendingToolCommandRegistry("run-1");
        ToolRpcDispatchedCommand write = command("run-1:step_1:call_write:attempt_1", "call_write", "project_write_file");
        registry.registerStep(1, List.of(write));

        ToolResultIngestResult disconnected = registry.accept(ToolRpcFinalCommand.builder()
                .commandId(write.getCommandId())
                .runId(write.getRunId())
                .stepIndex(write.getStepIndex())
                .toolCallId(write.getToolCallId())
                .toolName(write.getToolName())
                .toolResult(result(write, "error", "disconnected"))
                .source(ToolRpcFinalCommand.Source.DISCONNECTED)
                .build());

        assertEquals(ToolResultIngestStatus.COMPLETED, disconnected.getStatus());
        assertEquals(ToolResultIngestStatus.LATE, registry.accept(finalSuccess(write)).getStatus());
    }

    @Test
    void shouldDisposePendingCommandsOnRunCancel() {
        PendingToolCommandRegistry registry = new PendingToolCommandRegistry("run-1");
        ToolRpcDispatchedCommand write = command("run-1:step_1:call_write:attempt_1", "call_write", "project_write_file");
        ToolRpcDispatchedCommand cmd = command("run-1:step_1:call_cmd:attempt_1", "call_cmd", "project_run_command");
        registry.registerStep(1, List.of(write, cmd));

        assertEquals(List.of(write, cmd), registry.activePendingCommands(1));
        assertEquals(List.of(write.getCommandId(), cmd.getCommandId()), registry.disposeStep(1));
        assertEquals(List.of(), registry.activePendingCommands(1));
        assertEquals(ToolResultIngestStatus.LATE, registry.accept(finalSuccess(write)).getStatus());
        assertEquals(ToolResultIngestStatus.LATE, registry.accept(finalSuccess(cmd)).getStatus());
    }

    @Test
    void shouldRejectMismatchedRunAndStepAndToolFields() {
        PendingToolCommandRegistry registry = new PendingToolCommandRegistry("run-1");
        ToolRpcDispatchedCommand write = command("run-1:step_1:call_write:attempt_1", "call_write", "project_write_file");
        registry.registerStep(1, List.of(write));

        assertEquals(ToolResultIngestStatus.REJECTED, registry.accept(ToolRpcFinalCommand.builder()
                .commandId(write.getCommandId())
                .runId("run-2")
                .stepIndex(1)
                .toolCallId("call_write")
                .toolName("project_write_file")
                .toolResult(result(write, "success", "ok"))
                .source(ToolRpcFinalCommand.Source.ACTUAL)
                .build()).getStatus());
        assertEquals(ToolResultIngestStatus.REJECTED, registry.accept(ToolRpcFinalCommand.builder()
                .commandId(write.getCommandId())
                .runId("run-1")
                .stepIndex(9)
                .toolCallId("call_write")
                .toolName("project_write_file")
                .toolResult(result(write, "success", "ok"))
                .source(ToolRpcFinalCommand.Source.ACTUAL)
                .build()).getStatus());
        assertEquals(ToolResultIngestStatus.REJECTED, registry.accept(ToolRpcFinalCommand.builder()
                .commandId(write.getCommandId())
                .runId("run-1")
                .stepIndex(1)
                .toolCallId("call_other")
                .toolName("project_write_file")
                .toolResult(result(write, "success", "ok"))
                .source(ToolRpcFinalCommand.Source.ACTUAL)
                .build()).getStatus());
        assertEquals(ToolResultIngestStatus.REJECTED, registry.accept(ToolRpcFinalCommand.builder()
                .commandId(write.getCommandId())
                .runId("run-1")
                .stepIndex(1)
                .toolCallId("call_write")
                .toolName("project_run_command")
                .toolResult(result(write, "success", "ok"))
                .source(ToolRpcFinalCommand.Source.ACTUAL)
                .build()).getStatus());
    }

    private ToolRpcDispatchedCommand command(String commandId, String toolCallId, String toolName) {
        return ToolRpcDispatchedCommand.builder()
                .commandId(commandId)
                .runId("run-1")
                .stepIndex(1)
                .toolCallId(toolCallId)
                .toolName(toolName)
                .arguments(Map.of())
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
                .toolResult(result(command, "success", "ok"))
                .source(ToolRpcFinalCommand.Source.ACTUAL)
                .build();
    }

    private AgentToolResultItem result(ToolRpcDispatchedCommand command, String status, String summary) {
        return AgentToolResultItem.builder()
                .commandId(command.getCommandId())
                .runId(command.getRunId())
                .stepIndex(command.getStepIndex())
                .toolCallId(command.getToolCallId())
                .toolName(command.getToolName())
                .status(status)
                .summary(summary)
                .build();
    }
}
