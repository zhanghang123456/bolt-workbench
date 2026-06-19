package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto.ExecutorHeartbeatParams;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto.ExecutorReadyParams;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto.ToolProgressParams;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ToolRpcBusinessValidator {

    private static final Set<String> REQUIRED_SUPPORTED_TOOLS = Set.of(
            "project_write_file",
            "project_read_file",
            "project_run_command");

    private final ObjectMapper objectMapper;

    public ExecutorReadyParams validateExecutorReady(Object params) {
        ExecutorReadyParams readyParams = read(params, ExecutorReadyParams.class);
        requireEquals(1, readyParams.getProtocolVersion(), "protocolVersion must equal 1");
        requireText(readyParams.getRunId(), "runId is required");
        requireText(readyParams.getExecutorId(), "executorId is required");
        requirePositive(readyParams.getHeartbeatIntervalMs(), "heartbeatIntervalMs must be greater than 0");
        if (readyParams.getRuntime() == null || !"webcontainer".equals(readyParams.getRuntime().getKind())) {
            throw new InvalidRequestException("runtime.kind must equal webcontainer");
        }
        List<String> supportedTools = readyParams.getSupportedTools();
        if (supportedTools == null || !supportedTools.containsAll(REQUIRED_SUPPORTED_TOOLS)) {
            throw new InvalidRequestException("supportedTools must contain project_write_file, project_read_file, and project_run_command");
        }
        return readyParams;
    }

    public ExecutorHeartbeatParams validateExecutorHeartbeat(Object params) {
        ExecutorHeartbeatParams heartbeatParams = read(params, ExecutorHeartbeatParams.class);
        requireText(heartbeatParams.getRunId(), "runId is required");
        requireText(heartbeatParams.getExecutorId(), "executorId is required");
        requirePositive(heartbeatParams.getSequence(), "sequence must be greater than 0");
        return heartbeatParams;
    }

    public ToolProgressParams validateToolProgress(Object params) {
        ToolProgressParams progressParams = read(params, ToolProgressParams.class);
        requireText(progressParams.getCommandId(), "commandId is required");
        requireText(progressParams.getRunId(), "runId is required");
        requirePositive(progressParams.getStepIndex(), "stepIndex must be greater than 0");
        requireText(progressParams.getToolCallId(), "toolCallId is required");
        requireText(progressParams.getToolName(), "toolName is required");
        requirePositive(progressParams.getSequence(), "sequence must be greater than 0");
        requireText(progressParams.getDelta(), "delta is required");
        String stream = requireText(progressParams.getStream(), "stream is required");
        if (!"stdout".equalsIgnoreCase(stream) && !"stderr".equalsIgnoreCase(stream)) {
            throw new InvalidRequestException("stream must be stdout or stderr");
        }
        return progressParams;
    }

    private <T> T read(Object value, Class<T> targetType) {
        if (value == null) {
            throw new InvalidRequestException("params are required");
        }
        if (targetType.isInstance(value)) {
            return targetType.cast(value);
        }
        try {
            return objectMapper.convertValue(value, targetType);
        } catch (IllegalArgumentException ex) {
            throw new InvalidRequestException("params do not match expected schema");
        }
    }

    private String requireText(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new InvalidRequestException(message);
        }
        return value;
    }

    private void requirePositive(Integer value, String message) {
        if (value == null || value <= 0) {
            throw new InvalidRequestException(message);
        }
    }

    private void requireEquals(int expected, Integer actual, String message) {
        if (actual == null || actual != expected) {
            throw new InvalidRequestException(message);
        }
    }
}
