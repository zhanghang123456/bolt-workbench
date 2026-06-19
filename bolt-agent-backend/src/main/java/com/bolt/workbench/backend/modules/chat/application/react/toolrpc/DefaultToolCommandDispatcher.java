package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcCodec;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcNotification;
import com.bolt.workbench.backend.modules.chat.application.react.loop.ReActExecutionContext;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultItem;
import com.bolt.workbench.backend.modules.chat.application.tool.ToolCallFailureResult;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto.ToolCancelParams;
import com.bolt.workbench.backend.modules.llm.domain.LlmToolCall;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
@Slf4j
public class DefaultToolCommandDispatcher implements ToolCommandDispatcher {

    private static final long WRITE_FILE_DEADLINE_MS = 30_000L;
    private static final long RUN_COMMAND_DEADLINE_MS = 120_000L;

    private final BrowserExecutorRegistry browserExecutorRegistry;
    private final ToolArgumentValidator toolArgumentValidator;
    private final JsonRpcCodec jsonRpcCodec;
    private final ToolRpcRequestFactory toolRpcRequestFactory;
    private final ToolResultIngestor toolResultIngestor;
    private final ToolCommandTimeoutScheduler toolCommandTimeoutScheduler;
    private final ToolProgressBuffer toolProgressBuffer;
    private final Duration executorReadyTimeout;

    public DefaultToolCommandDispatcher(
            BrowserExecutorRegistry browserExecutorRegistry,
            ToolArgumentValidator toolArgumentValidator,
            JsonRpcCodec jsonRpcCodec,
            ToolRpcRequestFactory toolRpcRequestFactory,
            ToolResultIngestor toolResultIngestor,
            ToolCommandTimeoutScheduler toolCommandTimeoutScheduler,
            ToolProgressBuffer toolProgressBuffer,
            @Value("${bolt.chat.tool-rpc.executor-ready-timeout:5s}") Duration executorReadyTimeout) {
        this.browserExecutorRegistry = browserExecutorRegistry;
        this.toolArgumentValidator = toolArgumentValidator;
        this.jsonRpcCodec = jsonRpcCodec;
        this.toolRpcRequestFactory = toolRpcRequestFactory;
        this.toolResultIngestor = toolResultIngestor;
        this.toolCommandTimeoutScheduler = toolCommandTimeoutScheduler;
        this.toolProgressBuffer = toolProgressBuffer;
        this.executorReadyTimeout = executorReadyTimeout == null ? Duration.ofSeconds(5) : executorReadyTimeout;
    }

    @Override
    public Mono<ToolCommandDispatchResult> dispatch(
            ReActExecutionContext context,
            int stepIndex,
            List<LlmToolCall> toolCalls,
            Map<String, ToolCallFailureResult> syntheticFailures,
            PendingToolCommandRegistry pendingToolCommandRegistry) {
        List<ToolRpcDispatchedCommand> allCommands = new ArrayList<>();
        List<ToolRpcDispatchedCommand> websocketCandidates = new ArrayList<>();
        List<ToolRpcFinalCommand> immediateFinalCommands = new ArrayList<>();
        if (toolCalls == null || toolCalls.isEmpty()) {
            return Mono.just(ToolCommandDispatchResult.builder().build());
        }

        String runId = context.getRunSession().getRunState().getRunId();
        for (LlmToolCall toolCall : toolCalls) {
            if (toolCall == null) {
                continue;
            }
            String toolCallId = toolCall.getToolCallId();
            String commandId = buildCommandId(runId, stepIndex, toolCallId, 1);
            ToolRpcDispatchedCommand command = ToolRpcDispatchedCommand.builder()
                    .commandId(commandId)
                    .runId(runId)
                    .stepIndex(stepIndex)
                    .toolCallId(toolCallId)
                    .toolName(toolCall.getToolName())
                    .attempt(1)
                    .deadlineMs(resolveDeadlineMs(toolCall.getToolName()))
                    .arguments(Map.of())
                    .build();
            log.info(
                    "tool.command.created commandId={} runId={} stepIndex={} toolCallId={} toolName={} attempt={} syntheticEligible={}",
                    commandId,
                    runId,
                    stepIndex,
                    toolCallId,
                    toolCall == null ? null : toolCall.getToolName(),
                    1,
                    syntheticFailures != null && syntheticFailures.containsKey(toolCallId));
            ToolCallFailureResult syntheticFailure = syntheticFailures == null ? null : syntheticFailures.get(toolCallId);
            if (syntheticFailure != null && syntheticFailure.shouldAutoToolResult()) {
                allCommands.add(command);
                immediateFinalCommands.add(toSyntheticFailure(command, syntheticFailure));
                continue;
            }

            ToolArgumentValidationResult validation = toolArgumentValidator.validate(toolCall);
            if (!validation.isAccepted()) {
                allCommands.add(command);
                immediateFinalCommands.add(toValidationFailure(command, validation));
                continue;
            }

            command = ToolRpcDispatchedCommand.builder()
                    .commandId(commandId)
                    .runId(runId)
                    .stepIndex(stepIndex)
                    .toolCallId(toolCallId)
                    .toolName(toolCall.getToolName())
                    .attempt(1)
                    .deadlineMs(resolveDeadlineMs(toolCall.getToolName()))
                    .arguments(validation.getArguments())
                    .build();
            allCommands.add(command);
            websocketCandidates.add(command);
        }
        if (pendingToolCommandRegistry != null) {
            pendingToolCommandRegistry.registerStep(stepIndex, allCommands);
        }

        if (websocketCandidates.isEmpty()) {
            return Mono.just(ToolCommandDispatchResult.builder()
                    .allCommands(allCommands)
                    .websocketCommands(List.of())
                    .immediateFinalCommands(immediateFinalCommands)
                    .disconnectSubscription(ToolRpcDisconnectSubscription.NOOP)
                    .build());
        }

        List<String> toolCallIds = websocketCandidates.stream()
                .map(ToolRpcDispatchedCommand::getToolCallId)
                .toList();
        return browserExecutorRegistry.awaitReady(runId)
                .timeout(executorReadyTimeout)
                .map(connection -> dispatchWithConnection(
                        runId,
                        stepIndex,
                        allCommands,
                        websocketCandidates,
                        immediateFinalCommands,
                        pendingToolCommandRegistry,
                        context,
                        connection))
                .onErrorResume(java.util.concurrent.TimeoutException.class, error -> {
                    log.warn(
                            "tool.executor.ready_timeout runId={} stepIndex={} toolCallIds={} timeoutMs={}",
                            runId,
                            stepIndex,
                            toolCallIds,
                            executorReadyTimeout.toMillis());
                    List<ToolRpcFinalCommand> timeoutFailures = new ArrayList<>(immediateFinalCommands);
                    for (ToolRpcDispatchedCommand command : websocketCandidates) {
                        timeoutFailures.add(toTransportFailure(
                                command,
                                "TOOL_RPC_EXECUTOR_READY_TIMEOUT",
                                "Tool RPC executor did not become ready before dispatch"));
                    }
                    return Mono.just(ToolCommandDispatchResult.builder()
                            .allCommands(allCommands)
                            .websocketCommands(List.of())
                            .immediateFinalCommands(timeoutFailures)
                            .disconnectSubscription(ToolRpcDisconnectSubscription.NOOP)
                            .build());
                });
    }

    @Override
    public void handleExecutorDisconnect(ReActExecutionContext context, int stepIndex, String reason) {
        if (context == null || context.getRunSession() == null) {
            return;
        }
        PendingToolCommandRegistry pendingRegistry = context.getRunSession().getStep(stepIndex).getPendingToolCommandRegistry();
        handleExecutorDisconnect(pendingRegistry, context, stepIndex, reason);
    }

    private void handleExecutorDisconnect(
            PendingToolCommandRegistry pendingRegistry,
            ReActExecutionContext context,
            int stepIndex,
            String reason) {
        if (pendingRegistry == null) {
            return;
        }
        List<ToolRpcDispatchedCommand> pendingCommands = pendingRegistry.activePendingCommands(stepIndex);
        for (ToolRpcDispatchedCommand command : pendingCommands) {
            toolCommandTimeoutScheduler.cancel(command.getCommandId());
            toolResultIngestor.disconnect(command);
        }
    }

    @Override
    public void cancelActiveCommands(ReActExecutionContext context, int stepIndex, String reason) {
        if (context == null || context.getRunSession() == null) {
            return;
        }
        PendingToolCommandRegistry pendingRegistry = context.getRunSession().getStep(stepIndex).getPendingToolCommandRegistry();
        if (pendingRegistry == null) {
            return;
        }
        List<ToolRpcDispatchedCommand> pendingCommands = pendingRegistry.activePendingCommands(stepIndex);
        List<String> commandIds = pendingCommands.stream()
                .map(ToolRpcDispatchedCommand::getCommandId)
                .toList();
        emitCancelNotification(context.getRunSession().getRunState().getRunId(), commandIds, reason);
        pendingRegistry.disposeStep(stepIndex);
        for (ToolRpcDispatchedCommand command : pendingCommands) {
            toolCommandTimeoutScheduler.cancel(command.getCommandId());
            toolProgressBuffer.clear(command.getCommandId());
            log.warn(
                    "tool.command.cancelled commandId={} runId={} stepIndex={} toolCallId={} toolName={} reason={}",
                    command.getCommandId(),
                    command.getRunId(),
                    command.getStepIndex(),
                    command.getToolCallId(),
                    command.getToolName(),
                    firstNonBlank(reason, "cancelled"));
        }
        context.getRunSession().clearWaitingToolResults(stepIndex);
    }

    private ToolRpcFinalCommand toSyntheticFailure(
            ToolRpcDispatchedCommand command,
            ToolCallFailureResult failure) {
        return ToolRpcFinalCommand.builder()
                .commandId(command.getCommandId())
                .runId(command.getRunId())
                .stepIndex(command.getStepIndex())
                .toolCallId(command.getToolCallId())
                .toolName(command.getToolName())
                .toolResult(AgentToolResultItem.builder()
                        .commandId(command.getCommandId())
                        .runId(command.getRunId())
                        .stepIndex(command.getStepIndex())
                        .toolCallId(command.getToolCallId())
                        .toolName(command.getToolName())
                        .status("error")
                        .summary(firstNonBlank(failure.getMessage(), "Tool call validation failed"))
                        .errorCode(failure.getErrorCode())
                        .errorMessage(failure.getMessage())
                        .build())
                .source(ToolRpcFinalCommand.Source.SYNTHETIC)
                .build();
    }

    private ToolRpcFinalCommand toValidationFailure(
            ToolRpcDispatchedCommand command,
            ToolArgumentValidationResult validation) {
        return ToolRpcFinalCommand.builder()
                .commandId(command.getCommandId())
                .runId(command.getRunId())
                .stepIndex(command.getStepIndex())
                .toolCallId(command.getToolCallId())
                .toolName(command.getToolName())
                .toolResult(AgentToolResultItem.builder()
                        .commandId(command.getCommandId())
                        .runId(command.getRunId())
                        .stepIndex(command.getStepIndex())
                        .toolCallId(command.getToolCallId())
                        .toolName(command.getToolName())
                        .status("error")
                        .summary(firstNonBlank(validation.getErrorMessage(), "Tool arguments are invalid"))
                        .errorCode(validation.getErrorCode())
                        .errorMessage(validation.getErrorMessage())
                        .build())
                .source(ToolRpcFinalCommand.Source.SYNTHETIC)
                .build();
    }

    private ToolRpcFinalCommand toTransportFailure(
            ToolRpcDispatchedCommand command,
            String errorCode,
            String message) {
        return ToolRpcFinalCommand.builder()
                .commandId(command.getCommandId())
                .runId(command.getRunId())
                .stepIndex(command.getStepIndex())
                .toolCallId(command.getToolCallId())
                .toolName(command.getToolName())
                .toolResult(AgentToolResultItem.builder()
                        .commandId(command.getCommandId())
                        .runId(command.getRunId())
                        .stepIndex(command.getStepIndex())
                        .toolCallId(command.getToolCallId())
                        .toolName(command.getToolName())
                        .status("error")
                        .summary(message)
                        .errorCode(errorCode)
                        .errorMessage(message)
                        .build())
                .source(ToolRpcFinalCommand.Source.SYNTHETIC)
                .build();
    }

    private ToolCommandDispatchResult dispatchWithConnection(
            String runId,
            int stepIndex,
            List<ToolRpcDispatchedCommand> allCommands,
            List<ToolRpcDispatchedCommand> websocketCandidates,
            List<ToolRpcFinalCommand> immediateFinalCommands,
            PendingToolCommandRegistry pendingToolCommandRegistry,
            ReActExecutionContext context,
            BrowserExecutorRegistry.BrowserExecutorConnection connection) {
        ToolRpcDisconnectSubscription disconnectSubscription = browserExecutorRegistry.addDisconnectListener(
                runId,
                () -> handleExecutorDisconnect(pendingToolCommandRegistry, context, stepIndex, "Tool RPC executor disconnected"));
        List<ToolRpcDispatchedCommand> dispatchedCommands = new ArrayList<>();
        try {
            for (ToolRpcDispatchedCommand command : websocketCandidates) {
                if (!connection.supportsTool(command.getToolName())) {
                    immediateFinalCommands.add(toTransportFailure(
                            command,
                            "TOOL_RPC_TOOL_UNSUPPORTED",
                            "Tool RPC executor does not support tool"));
                    continue;
                }
                String payload = jsonRpcCodec.encode(toolRpcRequestFactory.createToolExecuteRequest(command));
                if (!connection.emit(payload)) {
                    immediateFinalCommands.add(toTransportFailure(
                            command,
                            "TOOL_RPC_DISPATCH_FAILED",
                            "Failed to dispatch Tool RPC command"));
                    continue;
                }
                log.info(
                        "tool.command.dispatched commandId={} runId={} stepIndex={} toolCallId={} toolName={} deadlineMs={} attempt={}",
                        command.getCommandId(),
                        command.getRunId(),
                        command.getStepIndex(),
                        command.getToolCallId(),
                        command.getToolName(),
                        command.getDeadlineMs(),
                        command.getAttempt());
                dispatchedCommands.add(command);
                ToolRpcDispatchedCommand scheduledCommand = command;
                toolCommandTimeoutScheduler.schedule(
                        scheduledCommand,
                        () -> toolResultIngestor.timeout(scheduledCommand));
            }
            if (dispatchedCommands.isEmpty()) {
                disconnectSubscription.close();
                disconnectSubscription = ToolRpcDisconnectSubscription.NOOP;
            }
        } catch (RuntimeException ex) {
            disconnectSubscription.close();
            throw ex;
        }
        return ToolCommandDispatchResult.builder()
                .allCommands(allCommands)
                .websocketCommands(List.copyOf(dispatchedCommands))
                .immediateFinalCommands(immediateFinalCommands)
                .disconnectSubscription(disconnectSubscription)
                .build();
    }

    private void emitCancelNotification(String runId, List<String> commandIds, String reason) {
        if (runId == null || commandIds == null || commandIds.isEmpty()) {
            return;
        }
        BrowserExecutorRegistry.BrowserExecutorConnection connection = browserExecutorRegistry.findByRunId(runId)
                .orElse(null);
        if (connection == null) {
            return;
        }
        String payload = jsonRpcCodec.encode(new JsonRpcNotification(
                JsonRpcCodec.VERSION,
                ToolRpcMethods.TOOL_CANCEL,
                ToolCancelParams.builder()
                        .runId(runId)
                        .commandIds(commandIds)
                        .reason(firstNonBlank(reason, "cancelled"))
                        .build()));
        if (!connection.emit(payload)) {
            log.warn(
                    "tool.command.cancelled commandIds={} runId={} stepIndex={} reason=cancel_notification_emit_failed",
                    commandIds,
                    runId,
                    "unknown");
        }
    }

    private String buildCommandId(String runId, int stepIndex, String toolCallId, int attempt) {
        return (runId == null ? "run" : runId)
                + ":step_"
                + stepIndex
                + ":"
                + (toolCallId == null ? "tool_call" : toolCallId)
                + ":attempt_"
                + attempt;
    }

    private long resolveDeadlineMs(String toolName) {
        if ("project_run_command".equals(toolName)) {
            return RUN_COMMAND_DEADLINE_MS;
        }
        return WRITE_FILE_DEADLINE_MS;
    }

    private String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first;
        }
        return second;
    }
}
