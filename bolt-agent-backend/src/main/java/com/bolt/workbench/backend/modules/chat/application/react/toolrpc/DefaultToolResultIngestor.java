package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSession;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSessionRegistry;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultItem;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class DefaultToolResultIngestor implements ToolResultIngestor {

    private final AgentRunSessionRegistry agentRunSessionRegistry;
    private final ToolProgressBuffer toolProgressBuffer;
    private final ToolCommandTimeoutScheduler toolCommandTimeoutScheduler;

    @Override
    public ToolResultIngestResult ingest(ToolRpcFinalCommand command) {
        ToolRpcFinalCommand finalCommand = validateActualResponse(command);
        if (finalCommand == null) {
            return ToolResultIngestResult.builder()
                    .status(ToolResultIngestStatus.REJECTED)
                    .reason("tool rpc final command is required")
                    .build();
        }
        log.info(
                "tool.result.received commandId={} runId={} stepIndex={} toolCallId={} toolName={} source={} responseId={}",
                finalCommand.getCommandId(),
                finalCommand.getRunId(),
                finalCommand.getStepIndex(),
                finalCommand.getToolCallId(),
                finalCommand.getToolName(),
                finalCommand.getSource(),
                finalCommand.getResponseId());
        if (!matchesResponseId(finalCommand)) {
            ToolResultIngestResult rejected = ToolResultIngestResult.builder()
                    .status(ToolResultIngestStatus.REJECTED)
                    .commandId(finalCommand.getCommandId())
                    .runId(finalCommand.getRunId())
                    .stepIndex(finalCommand.getStepIndex())
                    .toolCallId(finalCommand.getToolCallId())
                    .toolName(finalCommand.getToolName())
                    .reason("response id does not match commandId")
                    .build();
            logResult(finalCommand, rejected);
            return rejected;
        }
        ToolRpcFinalCommand mergedCommand = mergeProgressSnapshot(finalCommand);
        ToolResultIngestResult result = session(mergedCommand.getRunId()).acceptToolRpcFinalCommand(mergedCommand);
        if (result.getStatus() != ToolResultIngestStatus.REJECTED) {
            toolCommandTimeoutScheduler.cancel(mergedCommand.getCommandId());
            toolProgressBuffer.clear(mergedCommand.getCommandId());
        }
        logResult(mergedCommand, result);
        return result;
    }

    @Override
    public ToolResultIngestResult ingestSynthetic(ToolRpcFinalCommand command) {
        ToolResultIngestResult result = session(command.getRunId()).acceptToolRpcFinalCommand(command);
        if (result.getStatus() != ToolResultIngestStatus.REJECTED) {
            toolCommandTimeoutScheduler.cancel(command.getCommandId());
        }
        logResult(command, result);
        return result;
    }

    @Override
    public ToolResultIngestResult timeout(ToolRpcDispatchedCommand command) {
        ToolProgressBuffer.ProgressTail progressTail = toolProgressBuffer.drain(command.getCommandId());
        AgentToolResultItem item = AgentToolResultItem.builder()
                .commandId(command.getCommandId())
                .runId(command.getRunId())
                .stepIndex(command.getStepIndex())
                .toolCallId(command.getToolCallId())
                .toolName(command.getToolName())
                .status("timeout")
                .summary("Tool command timed out")
                .errorCode("TOOL_TIMEOUT")
                .stdoutTail(progressTail.stdoutTail())
                .stderrTail(progressTail.stderrTail())
                .stdoutPreview(progressTail.stdoutTail())
                .stderrPreview(progressTail.stderrTail())
                .build();
        return ingestSynthetic(ToolRpcFinalCommand.builder()
                .commandId(command.getCommandId())
                .runId(command.getRunId())
                .stepIndex(command.getStepIndex())
                .toolCallId(command.getToolCallId())
                .toolName(command.getToolName())
                .toolResult(item)
                .source(ToolRpcFinalCommand.Source.TIMED_OUT)
                .build());
    }

    @Override
    public ToolResultIngestResult disconnect(ToolRpcDispatchedCommand command) {
        ToolProgressBuffer.ProgressTail progressTail = toolProgressBuffer.drain(command.getCommandId());
        AgentToolResultItem item = AgentToolResultItem.builder()
                .commandId(command.getCommandId())
                .runId(command.getRunId())
                .stepIndex(command.getStepIndex())
                .toolCallId(command.getToolCallId())
                .toolName(command.getToolName())
                .status("error")
                .summary("Tool RPC executor disconnected")
                .errorCode("EXECUTOR_DISCONNECTED")
                .stdoutTail(progressTail.stdoutTail())
                .stderrTail(progressTail.stderrTail())
                .stdoutPreview(progressTail.stdoutTail())
                .stderrPreview(progressTail.stderrTail())
                .build();
        return ingestSynthetic(ToolRpcFinalCommand.builder()
                .commandId(command.getCommandId())
                .runId(command.getRunId())
                .stepIndex(command.getStepIndex())
                .toolCallId(command.getToolCallId())
                .toolName(command.getToolName())
                .toolResult(item)
                .source(ToolRpcFinalCommand.Source.DISCONNECTED)
                .build());
    }

    private AgentRunSession session(String runId) {
        return agentRunSessionRegistry.find(runId)
                .orElseThrow(() -> new InvalidRequestException("chat run session not found"));
    }

    private ToolRpcFinalCommand validateActualResponse(ToolRpcFinalCommand command) {
        if (command == null || command.getCommandId() == null) {
            return null;
        }
        return command;
    }

    private ToolRpcFinalCommand mergeProgressSnapshot(ToolRpcFinalCommand command) {
        if (command == null || command.getCommandId() == null) {
            throw new InvalidRequestException("tool rpc final command is required");
        }
        AgentToolResultItem item = command.getToolResult();
        if (item == null) {
            return command;
        }
        ToolProgressBuffer.ProgressTail progressTail = toolProgressBuffer.snapshot(command.getCommandId());
        String stdoutTail = firstNonBlank(item.getStdoutTail(), progressTail.stdoutTail());
        String stderrTail = firstNonBlank(item.getStderrTail(), progressTail.stderrTail());
        AgentToolResultItem mergedItem = AgentToolResultItem.builder()
                .commandId(item.getCommandId())
                .runId(item.getRunId())
                .stepIndex(item.getStepIndex())
                .toolCallId(item.getToolCallId())
                .status(item.getStatus())
                .summary(item.getSummary())
                .toolName(item.getToolName())
                .command(item.getCommand())
                .filePath(item.getFilePath())
                .content(item.getContent())
                .exitCode(item.getExitCode())
                .durationMs(item.getDurationMs())
                .stdoutTail(stdoutTail)
                .stderrTail(stderrTail)
                .stdoutPreview(firstNonBlank(item.getStdoutPreview(), stdoutTail))
                .stderrPreview(firstNonBlank(item.getStderrPreview(), stderrTail))
                .effectiveCwd(item.getEffectiveCwd())
                .bytes(item.getBytes())
                .lines(item.getLines())
                .sha256(item.getSha256())
                .writtenFiles(item.getWrittenFiles())
                .truncated(item.getTruncated())
                .errorCode(item.getErrorCode())
                .errorMessage(item.getErrorMessage())
                .build();
        return command.toBuilder().toolResult(mergedItem).build();
    }

    private String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first;
        }
        return second;
    }

    private boolean matchesResponseId(ToolRpcFinalCommand command) {
        if (command == null) {
            return false;
        }
        return command.getCommandId() != null
                && command.getResponseId() != null
                && command.getCommandId().equals(command.getResponseId());
    }

    private void logResult(ToolRpcFinalCommand command, ToolResultIngestResult result) {
        if (command == null || result == null || result.getStatus() == null) {
            return;
        }
        String pattern =
                "{} commandId={} runId={} stepIndex={} toolCallId={} toolName={} reason={}";
        Object[] args = new Object[] {
                eventName(result.getStatus()),
                command.getCommandId(),
                command.getRunId(),
                command.getStepIndex(),
                command.getToolCallId(),
                command.getToolName(),
                result.getReason()
        };
        switch (result.getStatus()) {
            case COMPLETED -> log.info(pattern, args);
            case PENDING -> log.info(pattern, args);
            case DUPLICATE -> log.warn(pattern, args);
            case LATE -> log.warn(pattern, args);
            case REJECTED -> log.error(pattern, args);
        }
    }

    private String eventName(ToolResultIngestStatus status) {
        return switch (status) {
            case COMPLETED -> "tool.result.accepted";
            case PENDING -> "tool.result.accepted";
            case DUPLICATE -> "tool.result.duplicate";
            case LATE -> "tool.result.late";
            case REJECTED -> "tool.result.rejected";
        };
    }
}
