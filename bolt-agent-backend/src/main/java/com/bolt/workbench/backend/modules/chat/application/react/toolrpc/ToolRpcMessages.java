package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Map;

public final class ToolRpcMessages {

    public static final String JSONRPC_VERSION = "2.0";
    public static final String METHOD_TOOL_EXECUTE = "tool/execute";
    public static final String METHOD_TOOL_PROGRESS = "tool/progress";

    private ToolRpcMessages() {
    }

    public interface InboundMessage {
    }

    public interface FinalMessage extends InboundMessage {

        String commandId();

        String runId();

        Integer stepIndex();

        String toolCallId();

        String toolName();
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ExecuteRequest(
            String jsonrpc,
            String id,
            String method,
            ExecuteParams params) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ExecuteParams(
            String commandId,
            String runId,
            Integer stepIndex,
            String toolCallId,
            String toolName,
            Map<String, Object> arguments,
            Long deadlineMs) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProgressNotification(
            String jsonrpc,
            String method,
            ProgressParams params) implements InboundMessage {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProgressParams(
            String commandId,
            String runId,
            Integer stepIndex,
            String toolCallId,
            String toolName,
            String stream,
            Integer sequence,
            String delta) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ResultEnvelope(
            String jsonrpc,
            String id,
            ResultPayload result) implements FinalMessage {

        @Override
        public String commandId() {
            return result == null ? null : result.commandId();
        }

        @Override
        public String runId() {
            return result == null ? null : result.runId();
        }

        @Override
        public Integer stepIndex() {
            return result == null ? null : result.stepIndex();
        }

        @Override
        public String toolCallId() {
            return result == null ? null : result.toolCallId();
        }

        @Override
        public String toolName() {
            return result == null ? null : result.toolName();
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ResultPayload(
            String commandId,
            String runId,
            Integer stepIndex,
            String toolCallId,
            String toolName,
            String status,
            String summary,
            Map<String, Object> data) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ErrorEnvelope(
            String jsonrpc,
            String id,
            ErrorObject error) implements FinalMessage {

        @Override
        public String commandId() {
            return error == null || error.data() == null ? null : error.data().commandId();
        }

        @Override
        public String runId() {
            return error == null || error.data() == null ? null : error.data().runId();
        }

        @Override
        public Integer stepIndex() {
            return error == null || error.data() == null ? null : error.data().stepIndex();
        }

        @Override
        public String toolCallId() {
            return error == null || error.data() == null ? null : error.data().toolCallId();
        }

        @Override
        public String toolName() {
            return error == null || error.data() == null ? null : error.data().toolName();
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ErrorObject(
            Integer code,
            String message,
            ErrorData data) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ErrorData(
            String commandId,
            String runId,
            Integer stepIndex,
            String toolCallId,
            String toolName,
            String errorCode,
            String stdoutTail,
            String stderrTail,
            Integer exitCode,
            Long durationMs,
            String summary,
            String command,
            String filePath,
            Integer bytes,
            Integer lines,
            String sha256,
            String effectiveCwd,
            List<String> failedFiles,
            String reason) {
    }
}
