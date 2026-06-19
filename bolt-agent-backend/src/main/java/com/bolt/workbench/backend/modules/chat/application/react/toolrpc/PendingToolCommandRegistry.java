package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultBatch;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultItem;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class PendingToolCommandRegistry {

    private final String runId;
    private final Map<String, RegisteredCommand> commandsById = new LinkedHashMap<>();
    private final Map<Integer, StepTracker> stepsByIndex = new LinkedHashMap<>();

    public PendingToolCommandRegistry(String runId) {
        this.runId = runId;
    }

    public synchronized void registerStep(int stepIndex, List<ToolRpcDispatchedCommand> commands) {
        StepTracker stepTracker = new StepTracker(stepIndex);
        if (commands != null) {
            for (ToolRpcDispatchedCommand command : commands) {
                if (command == null || command.getCommandId() == null) {
                    continue;
                }
                if (commandsById.containsKey(command.getCommandId())) {
                    throw new InvalidRequestException("commandId is already registered: " + command.getCommandId());
                }
                RegisteredCommand registered = new RegisteredCommand(command);
                commandsById.put(command.getCommandId(), registered);
                stepTracker.commandIds.add(command.getCommandId());
                stepTracker.expectedToolCallIds.add(command.getToolCallId());
            }
        }
        stepsByIndex.put(stepIndex, stepTracker);
    }

    public synchronized Optional<ToolRpcDispatchedCommand> find(String commandId) {
        RegisteredCommand command = commandsById.get(commandId);
        return command == null ? Optional.empty() : Optional.of(command.command);
    }

    public synchronized boolean hasPendingCommands(int stepIndex) {
        StepTracker tracker = stepsByIndex.get(stepIndex);
        if (tracker == null) {
            return false;
        }
        for (String commandId : tracker.commandIds) {
            RegisteredCommand command = commandsById.get(commandId);
            if (command != null && command.state == CommandState.PENDING) {
                return true;
            }
        }
        return false;
    }

    public synchronized List<ToolRpcDispatchedCommand> activePendingCommands(int stepIndex) {
        StepTracker tracker = stepsByIndex.get(stepIndex);
        if (tracker == null) {
            return List.of();
        }
        List<ToolRpcDispatchedCommand> pending = new ArrayList<>();
        for (String commandId : tracker.commandIds) {
            RegisteredCommand command = commandsById.get(commandId);
            if (command != null && command.state == CommandState.PENDING) {
                pending.add(command.command);
            }
        }
        return List.copyOf(pending);
    }

    public synchronized List<String> disposeStep(int stepIndex) {
        StepTracker tracker = stepsByIndex.get(stepIndex);
        if (tracker == null) {
            return List.of();
        }
        tracker.disposed = true;
        List<String> disposedCommandIds = new ArrayList<>();
        for (String commandId : tracker.commandIds) {
            RegisteredCommand command = commandsById.get(commandId);
            if (command != null && command.state == CommandState.PENDING) {
                command.state = CommandState.DISPOSED;
                disposedCommandIds.add(commandId);
            }
        }
        return List.copyOf(disposedCommandIds);
    }

    public synchronized ToolResultIngestResult accept(ToolRpcFinalCommand finalCommand) {
        if (finalCommand == null || finalCommand.getCommandId() == null) {
            return ToolResultIngestResult.builder()
                    .status(ToolResultIngestStatus.REJECTED)
                    .reason("commandId is required")
                    .build();
        }
        RegisteredCommand registered = commandsById.get(finalCommand.getCommandId());
        if (registered == null) {
            return reject(finalCommand, "commandId is not registered");
        }
        if (!matches(registered.command.getRunId(), finalCommand.getRunId())) {
            return reject(finalCommand, "runId does not match registered command");
        }
        if (registered.command.getStepIndex() != finalCommand.getStepIndex()) {
            return reject(finalCommand, "stepIndex does not match registered command");
        }
        if (!matches(registered.command.getToolCallId(), finalCommand.getToolCallId())) {
            return reject(finalCommand, "toolCallId does not match registered command");
        }
        if (!matches(registered.command.getToolName(), finalCommand.getToolName())) {
            return reject(finalCommand, "toolName does not match registered command");
        }
        if (registered.state == CommandState.FINAL_COMPLETED) {
            return status(finalCommand, ToolResultIngestStatus.DUPLICATE, null);
        }
        if (registered.state == CommandState.FINAL_TIMED_OUT
                || registered.state == CommandState.FINAL_DISCONNECTED
                || registered.state == CommandState.DISPOSED) {
            return status(finalCommand, ToolResultIngestStatus.LATE, null);
        }
        registered.finalCommand = finalCommand;
        StepTracker tracker = stepsByIndex.get(finalCommand.getStepIndex());
        if (tracker == null) {
            return reject(finalCommand, "stepIndex is not registered");
        }
        registered.state = resolveFinalState(finalCommand);
        tracker.finalResultsByCommandId.put(finalCommand.getCommandId(), finalCommand.getToolResult());
        if (!allCommandsFinal(tracker)) {
            return status(finalCommand, ToolResultIngestStatus.PENDING, null);
        }
        AgentToolResultBatch batch = buildBatch(tracker);
        log.info(
                "tool.step.batch_completed runId={} stepIndex={} commandIds={} commandCount={} toolCallCount={}",
                runId,
                tracker.stepIndex,
                tracker.commandIds,
                tracker.commandIds.size(),
                tracker.expectedToolCallIds.size());
        return status(finalCommand, ToolResultIngestStatus.COMPLETED, batch);
    }

    private boolean allCommandsFinal(StepTracker tracker) {
        for (String commandId : tracker.commandIds) {
            RegisteredCommand registered = commandsById.get(commandId);
            if (registered == null || registered.state == CommandState.PENDING) {
                return false;
            }
        }
        return true;
    }

    private AgentToolResultBatch buildBatch(StepTracker tracker) {
        List<AgentToolResultItem> results = new ArrayList<>();
        for (String commandId : tracker.commandIds) {
            AgentToolResultItem item = tracker.finalResultsByCommandId.get(commandId);
            if (item != null) {
                results.add(item);
            }
        }
        return AgentToolResultBatch.builder()
                .stepIndex(tracker.stepIndex)
                .toolResults(results)
                .expectedToolCallIds(List.copyOf(tracker.expectedToolCallIds))
                .finalCommandIds(List.copyOf(tracker.commandIds))
                .build();
    }

    private ToolResultIngestResult reject(ToolRpcFinalCommand finalCommand, String reason) {
        return status(finalCommand, ToolResultIngestStatus.REJECTED, null, reason);
    }

    private CommandState resolveFinalState(ToolRpcFinalCommand finalCommand) {
        if (finalCommand != null && finalCommand.isTimedOut()) {
            return CommandState.FINAL_TIMED_OUT;
        }
        if (finalCommand != null && finalCommand.isDisconnected()) {
            return CommandState.FINAL_DISCONNECTED;
        }
        return CommandState.FINAL_COMPLETED;
    }

    private ToolResultIngestResult status(
            ToolRpcFinalCommand finalCommand,
            ToolResultIngestStatus status,
            AgentToolResultBatch batch) {
        return status(finalCommand, status, batch, null);
    }

    private ToolResultIngestResult status(
            ToolRpcFinalCommand finalCommand,
            ToolResultIngestStatus status,
            AgentToolResultBatch batch,
            String reason) {
        return ToolResultIngestResult.builder()
                .status(status)
                .commandId(finalCommand.getCommandId())
                .runId(finalCommand.getRunId())
                .stepIndex(finalCommand.getStepIndex())
                .toolCallId(finalCommand.getToolCallId())
                .toolName(finalCommand.getToolName())
                .completedBatch(batch)
                .reason(reason)
                .build();
    }

    private boolean matches(String expected, String actual) {
        return expected == null ? actual == null : expected.equals(actual);
    }

    private enum CommandState {
        PENDING,
        FINAL_COMPLETED,
        FINAL_TIMED_OUT,
        FINAL_DISCONNECTED,
        DISPOSED
    }

    private static class RegisteredCommand {

        private final ToolRpcDispatchedCommand command;
        private CommandState state = CommandState.PENDING;
        private ToolRpcFinalCommand finalCommand;

        private RegisteredCommand(ToolRpcDispatchedCommand command) {
            this.command = command;
        }
    }

    private static class StepTracker {

        private final int stepIndex;
        private final List<String> commandIds = new ArrayList<>();
        private final Set<String> expectedToolCallIds = new LinkedHashSet<>();
        private final Map<String, AgentToolResultItem> finalResultsByCommandId = new LinkedHashMap<>();
        private boolean disposed;

        private StepTracker(int stepIndex) {
            this.stepIndex = stepIndex;
        }
    }
}
