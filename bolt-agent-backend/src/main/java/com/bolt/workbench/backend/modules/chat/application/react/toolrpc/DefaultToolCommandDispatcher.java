package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.modules.chat.application.react.loop.ReActExecutionContext;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultItem;
import com.bolt.workbench.backend.modules.chat.application.tool.ToolCallFailureResult;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptors;
import com.bolt.workbench.backend.modules.llm.domain.LlmToolCall;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class DefaultToolCommandDispatcher implements ToolCommandDispatcher {

    private static final long WRITE_FILE_DEADLINE_MS = 30_000L;
    private static final long RUN_COMMAND_DEADLINE_MS = 120_000L;

    private final BrowserExecutorRegistry browserExecutorRegistry;
    private final ToolArgumentValidator toolArgumentValidator;
    private final ToolRpcMessageCodec toolRpcMessageCodec;
    private final ToolResultIngestor toolResultIngestor;
    private final ToolCommandTimeoutScheduler toolCommandTimeoutScheduler;

    @Override
    public ToolCommandDispatchResult dispatch(
            ReActExecutionContext context,
            int stepIndex,
            List<LlmToolCall> toolCalls,
            Map<String, ToolCallFailureResult> syntheticFailures) {
        List<ToolRpcDispatchedCommand> allCommands = new ArrayList<>();
        List<ToolRpcDispatchedCommand> websocketCommands = new ArrayList<>();
        List<ToolRpcFinalCommand> immediateFinalCommands = new ArrayList<>();
        if (toolCalls == null || toolCalls.isEmpty()) {
            return ToolCommandDispatchResult.builder().build();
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
                log.warn(
                        "tool.result.rejected commandId={} runId={} stepIndex={} toolCallId={} toolName={} reason=synthetic_validation errorCode={}",
                        command.getCommandId(),
                        command.getRunId(),
                        command.getStepIndex(),
                        command.getToolCallId(),
                        command.getToolName(),
                        syntheticFailure.getErrorCode());
                continue;
            }

            ToolArgumentValidationResult validation = toolArgumentValidator.validate(toolCall);
            if (!validation.isAccepted()) {
                allCommands.add(command);
                immediateFinalCommands.add(toValidationFailure(command, validation));
                log.warn(
                        "tool.result.rejected commandId={} runId={} stepIndex={} toolCallId={} toolName={} reason=argument_validation errorCode={}",
                        command.getCommandId(),
                        command.getRunId(),
                        command.getStepIndex(),
                        command.getToolCallId(),
                        command.getToolName(),
                        validation.getErrorCode());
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
            websocketCommands.add(command);
        }

        ToolRpcDisconnectSubscription disconnectSubscription = ToolRpcDisconnectSubscription.NOOP;
        if (!websocketCommands.isEmpty()) {
            BrowserExecutorRegistry.BrowserExecutorConnection connection = browserExecutorRegistry.find(runId)
                    .orElseThrow(() -> new InvalidRequestException("Tool RPC executor is not connected"));
            disconnectSubscription = browserExecutorRegistry.addDisconnectListener(
                    runId,
                    () -> context.getRunSession().signalToolRpcFailure("Tool RPC executor disconnected"));
            try {
                for (ToolRpcDispatchedCommand command : websocketCommands) {
                    if (!connection.emit(toolRpcMessageCodec.encodeRequest(command.toRequest()))) {
                        throw new InvalidRequestException("Failed to dispatch Tool RPC command");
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
                    ToolRpcDispatchedCommand scheduledCommand = command;
                    toolCommandTimeoutScheduler.schedule(
                            scheduledCommand,
                            () -> toolResultIngestor.timeout(scheduledCommand));
                }
            } catch (RuntimeException ex) {
                disconnectSubscription.close();
                throw ex;
            }
        }

        return ToolCommandDispatchResult.builder()
                .allCommands(allCommands)
                .websocketCommands(websocketCommands)
                .immediateFinalCommands(immediateFinalCommands)
                .disconnectSubscription(disconnectSubscription)
                .build();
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
        if (ProjectActionToolDescriptors.PROJECT_RUN_COMMAND.equals(toolName)) {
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
