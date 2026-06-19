package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcErrorResponse;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcSuccessResponse;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultItem;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto.ToolErrorData;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto.ToolResultPayload;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ToolRpcResponseMapper {

    private final ObjectMapper objectMapper;

    public ToolRpcFinalCommand fromSuccess(JsonRpcSuccessResponse response) {
        ToolResultPayload payload = convert(response == null ? null : response.result(), ToolResultPayload.class);
        if (payload == null) {
            throw new InvalidRequestException("Tool RPC success payload is required");
        }
        Map<String, Object> data = payload.getData() == null ? Map.of() : payload.getData();
        String filePath = text(data, "filePath");
        return ToolRpcFinalCommand.builder()
                .commandId(payload.getCommandId())
                .runId(payload.getRunId())
                .stepIndex(payload.getStepIndex() == null ? 0 : payload.getStepIndex())
                .toolCallId(payload.getToolCallId())
                .toolName(payload.getToolName())
                .toolResult(AgentToolResultItem.builder()
                        .commandId(payload.getCommandId())
                        .runId(payload.getRunId())
                        .stepIndex(payload.getStepIndex())
                        .toolCallId(payload.getToolCallId())
                        .toolName(payload.getToolName())
                        .status(payload.getStatus())
                        .summary(payload.getSummary())
                        .command(text(data, "command"))
                        .filePath(filePath)
                        .content(text(data, "content"))
                        .writtenFiles(filePath == null ? null : List.of(filePath))
                        .stdoutTail(text(data, "stdoutTail"))
                        .stderrTail(text(data, "stderrTail"))
                        .stdoutPreview(text(data, "stdoutTail"))
                        .stderrPreview(text(data, "stderrTail"))
                        .exitCode(integer(data, "exitCode"))
                        .durationMs(longValue(data, "durationMs"))
                        .bytes(integer(data, "bytes"))
                        .lines(integer(data, "lines"))
                        .sha256(text(data, "sha256"))
                        .effectiveCwd(text(data, "effectiveCwd"))
                        .build())
                .source(ToolRpcFinalCommand.Source.ACTUAL)
                .responseId(response.id() == null ? null : response.id().asString())
                .build();
    }

    public ToolRpcFinalCommand fromError(JsonRpcErrorResponse response) {
        ToolErrorData data = convert(response == null || response.error() == null ? null : response.error().data(), ToolErrorData.class);
        String errorMessage = response == null || response.error() == null ? null : response.error().message();
        return ToolRpcFinalCommand.builder()
                .commandId(data == null ? null : data.getCommandId())
                .runId(data == null ? null : data.getRunId())
                .stepIndex(data == null || data.getStepIndex() == null ? 0 : data.getStepIndex())
                .toolCallId(data == null ? null : data.getToolCallId())
                .toolName(data == null ? null : data.getToolName())
                .toolResult(AgentToolResultItem.builder()
                        .commandId(data == null ? null : data.getCommandId())
                        .runId(data == null ? null : data.getRunId())
                        .stepIndex(data == null ? null : data.getStepIndex())
                        .toolCallId(data == null ? null : data.getToolCallId())
                        .toolName(data == null ? null : data.getToolName())
                        .status("error")
                        .summary(firstNonBlank(data == null ? null : data.getSummary(), errorMessage))
                        .errorCode(data == null ? null : data.getErrorCode())
                        .errorMessage(errorMessage)
                        .command(data == null ? null : data.getCommand())
                        .filePath(data == null ? null : data.getFilePath())
                        .content(data == null ? null : data.getContent())
                        .stdoutTail(data == null ? null : data.getStdoutTail())
                        .stderrTail(data == null ? null : data.getStderrTail())
                        .stdoutPreview(data == null ? null : data.getStdoutTail())
                        .stderrPreview(data == null ? null : data.getStderrTail())
                        .exitCode(data == null ? null : data.getExitCode())
                        .durationMs(data == null ? null : data.getDurationMs())
                        .bytes(data == null ? null : data.getBytes())
                        .lines(data == null ? null : data.getLines())
                        .sha256(data == null ? null : data.getSha256())
                        .effectiveCwd(data == null ? null : data.getEffectiveCwd())
                        .build())
                .source(ToolRpcFinalCommand.Source.ACTUAL)
                .responseId(response == null || response.id() == null ? null : response.id().asString())
                .build();
    }

    private <T> T convert(Object value, Class<T> targetType) {
        if (value == null) {
            return null;
        }
        if (targetType.isInstance(value)) {
            return targetType.cast(value);
        }
        try {
            return objectMapper.convertValue(value, targetType);
        } catch (IllegalArgumentException ex) {
            throw new InvalidRequestException("Tool RPC payload type mismatch: " + targetType.getSimpleName());
        }
    }

    private String text(Map<String, Object> data, String key) {
        if (data == null) {
            return null;
        }
        Object value = data.get(key);
        return value == null ? null : String.valueOf(value);
    }

    private Integer integer(Map<String, Object> data, String key) {
        if (data == null) {
            return null;
        }
        Object value = data.get(key);
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            return Integer.parseInt(text);
        }
        return null;
    }

    private Long longValue(Map<String, Object> data, String key) {
        if (data == null) {
            return null;
        }
        Object value = data.get(key);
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
}
