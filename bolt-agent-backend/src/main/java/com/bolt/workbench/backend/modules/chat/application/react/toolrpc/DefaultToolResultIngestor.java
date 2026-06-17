package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSession;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSessionRegistry;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultItem;
import java.util.List;
import java.util.Map;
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
    public ToolResultIngestResult ingest(ToolRpcMessages.FinalMessage message) {
        ToolRpcFinalCommand finalCommand = toFinalCommand(message);
        log.info(
                "tool.result.received commandId={} runId={} stepIndex={} toolCallId={} toolName={} source={}",
                finalCommand.getCommandId(),
                finalCommand.getRunId(),
                finalCommand.getStepIndex(),
                finalCommand.getToolCallId(),
                finalCommand.getToolName(),
                finalCommand.getSource());
        ToolResultIngestResult result = session(finalCommand.getRunId()).acceptToolRpcFinalCommand(finalCommand);
        if (result.getStatus() != ToolResultIngestStatus.REJECTED) {
            toolCommandTimeoutScheduler.cancel(finalCommand.getCommandId());
        }
        logResult(finalCommand, result);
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
                .status("timed_out")
                .summary("Command timed out after " + command.getDeadlineMs() + " ms")
                .errorCode("TIMED_OUT")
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

    private AgentRunSession session(String runId) {
        return agentRunSessionRegistry.find(runId)
                .orElseThrow(() -> new InvalidRequestException("chat run session not found"));
    }

    private ToolRpcFinalCommand toFinalCommand(ToolRpcMessages.FinalMessage message) {
        if (message instanceof ToolRpcMessages.ResultEnvelope resultEnvelope) {
            ToolRpcMessages.ResultPayload payload = resultEnvelope.result();
            Map<String, Object> data = payload == null || payload.data() == null ? Map.of() : payload.data();
            ToolProgressBuffer.ProgressTail progressTail = toolProgressBuffer.drain(payload.commandId());
            String stdoutTail = firstNonBlank(asText(data, "stdoutTail"), progressTail.stdoutTail());
            String stderrTail = firstNonBlank(asText(data, "stderrTail"), progressTail.stderrTail());
            String filePath = asText(data, "filePath");
            return ToolRpcFinalCommand.builder()
                    .commandId(payload.commandId())
                    .runId(payload.runId())
                    .stepIndex(payload.stepIndex() == null ? 0 : payload.stepIndex())
                    .toolCallId(payload.toolCallId())
                    .toolName(payload.toolName())
                    .toolResult(AgentToolResultItem.builder()
                            .commandId(payload.commandId())
                            .runId(payload.runId())
                            .stepIndex(payload.stepIndex())
                            .toolCallId(payload.toolCallId())
                            .toolName(payload.toolName())
                            .status(firstNonBlank(payload.status(), "success"))
                            .summary(payload.summary())
                            .command(asText(data, "command"))
                            .filePath(filePath)
                            .writtenFiles(filePath == null ? null : List.of(filePath))
                            .stdoutTail(stdoutTail)
                            .stderrTail(stderrTail)
                            .stdoutPreview(stdoutTail)
                            .stderrPreview(stderrTail)
                            .exitCode(asInteger(data, "exitCode"))
                            .durationMs(asLong(data, "durationMs"))
                            .bytes(asInteger(data, "bytes"))
                            .lines(asInteger(data, "lines"))
                            .sha256(asText(data, "sha256"))
                            .effectiveCwd(asText(data, "effectiveCwd"))
                            .build())
                    .source(ToolRpcFinalCommand.Source.ACTUAL)
                    .build();
        }
        if (message instanceof ToolRpcMessages.ErrorEnvelope errorEnvelope) {
            ToolRpcMessages.ErrorObject errorObject = errorEnvelope.error();
            ToolRpcMessages.ErrorData data = errorObject == null ? null : errorObject.data();
            ToolProgressBuffer.ProgressTail progressTail = toolProgressBuffer.drain(data == null ? null : data.commandId());
            String stdoutTail = firstNonBlank(data == null ? null : data.stdoutTail(), progressTail.stdoutTail());
            String stderrTail = firstNonBlank(data == null ? null : data.stderrTail(), progressTail.stderrTail());
            return ToolRpcFinalCommand.builder()
                    .commandId(data == null ? null : data.commandId())
                    .runId(data == null ? null : data.runId())
                    .stepIndex(data == null || data.stepIndex() == null ? 0 : data.stepIndex())
                    .toolCallId(data == null ? null : data.toolCallId())
                    .toolName(data == null ? null : data.toolName())
                    .toolResult(AgentToolResultItem.builder()
                            .commandId(data == null ? null : data.commandId())
                            .runId(data == null ? null : data.runId())
                            .stepIndex(data == null ? null : data.stepIndex())
                            .toolCallId(data == null ? null : data.toolCallId())
                            .toolName(data == null ? null : data.toolName())
                            .status("error")
                            .summary(firstNonBlank(data == null ? null : data.summary(), errorObject == null ? null : errorObject.message()))
                            .errorCode(data == null ? null : data.errorCode())
                            .errorMessage(errorObject == null ? null : errorObject.message())
                            .command(data == null ? null : data.command())
                            .filePath(data == null ? null : data.filePath())
                            .stdoutTail(stdoutTail)
                            .stderrTail(stderrTail)
                            .stdoutPreview(stdoutTail)
                            .stderrPreview(stderrTail)
                            .exitCode(data == null ? null : data.exitCode())
                            .durationMs(data == null ? null : data.durationMs())
                            .bytes(data == null ? null : data.bytes())
                            .lines(data == null ? null : data.lines())
                            .sha256(data == null ? null : data.sha256())
                            .effectiveCwd(data == null ? null : data.effectiveCwd())
                            .build())
                    .source(ToolRpcFinalCommand.Source.ACTUAL)
                    .build();
        }
        throw new InvalidRequestException("Unsupported Tool RPC final message");
    }

    private String asText(Map<String, Object> data, String fieldName) {
        if (data == null || fieldName == null) {
            return null;
        }
        Object value = data.get(fieldName);
        return value == null ? null : String.valueOf(value);
    }

    private Integer asInteger(Map<String, Object> data, String fieldName) {
        if (data == null || fieldName == null) {
            return null;
        }
        Object value = data.get(fieldName);
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            return Integer.parseInt(text);
        }
        return null;
    }

    private Long asLong(Map<String, Object> data, String fieldName) {
        if (data == null || fieldName == null) {
            return null;
        }
        Object value = data.get(fieldName);
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            return Long.parseLong(text);
        }
        return null;
    }

    private String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first;
        }
        return second;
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
            case DUPLICATE -> log.warn(pattern, args);
            case LATE -> log.warn(pattern, args);
            case REJECTED -> log.error(pattern, args);
            case PENDING -> {
            }
        }
    }

    private String eventName(ToolResultIngestStatus status) {
        return switch (status) {
            case COMPLETED -> "tool.result.accepted";
            case DUPLICATE -> "tool.result.duplicate";
            case LATE -> "tool.result.late";
            case REJECTED -> "tool.result.rejected";
            case PENDING -> "tool.result.pending";
        };
    }
}
