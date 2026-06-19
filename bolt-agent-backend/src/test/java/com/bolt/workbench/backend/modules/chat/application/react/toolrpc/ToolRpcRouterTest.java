package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcCodec;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcErrorCodes;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcErrorObject;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcErrorResponse;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcId;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcNotification;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcOutboundMessage;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcRequest;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcSuccessResponse;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultItem;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto.ExecutorReadyResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.socket.WebSocketSession;

class ToolRpcRouterTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final JsonRpcCodec jsonRpcCodec = new JsonRpcCodec(objectMapper);
    private final ToolProgressBuffer toolProgressBuffer = new ToolProgressBuffer();
    private final InMemoryBrowserExecutorRegistry browserExecutorRegistry = new InMemoryBrowserExecutorRegistry();
    private final RecordingToolResultIngestor toolResultIngestor = new RecordingToolResultIngestor();
    private final ToolRpcRouter toolRpcRouter = new ToolRpcRouter(
            jsonRpcCodec,
            new ToolRpcBusinessValidator(objectMapper),
            new ExecutorReadyHandler(browserExecutorRegistry),
            new ExecutorHeartbeatHandler(browserExecutorRegistry),
            toolProgressBuffer,
            new ToolRpcResponseMapper(objectMapper),
            toolResultIngestor);

    private WebSocketSession session;
    private Map<String, Object> sessionAttributes;

    @BeforeEach
    void setUp() {
        session = mock(WebSocketSession.class);
        sessionAttributes = new HashMap<>();
        sessionAttributes.put(ToolRpcRouter.SESSION_SENDER_ATTRIBUTE, (java.util.function.Consumer<String>) payload -> {
        });
        when(session.getId()).thenReturn("session-1");
        when(session.getAttributes()).thenReturn(sessionAttributes);
    }

    @Test
    void executorReadyRegistersExecutor() {
        List<JsonRpcOutboundMessage> responses = toolRpcRouter.handle(
                session,
                new JsonRpcRequest(
                        JsonRpcCodec.VERSION,
                        JsonRpcId.of("ready-1"),
                        ToolRpcMethods.EXECUTOR_READY,
                        readyParams()));

        JsonRpcSuccessResponse response = assertInstanceOf(JsonRpcSuccessResponse.class, responses.get(0));
        ExecutorReadyResult result = assertInstanceOf(ExecutorReadyResult.class, response.result());
        assertEquals("run-1", result.getRunId());
        assertTrue(browserExecutorRegistry.findByRunId("run-1").isPresent());
    }

    @Test
    void executorReadyInvalidParamsReturnsJsonRpcError() {
        List<JsonRpcOutboundMessage> responses = toolRpcRouter.handle(
                session,
                new JsonRpcRequest(
                        JsonRpcCodec.VERSION,
                        JsonRpcId.of("ready-2"),
                        ToolRpcMethods.EXECUTOR_READY,
                        Map.of(
                                "protocolVersion", 0,
                                "runId", "run-1",
                                "executorId", "executor-1",
                                "supportedTools", List.of("project_write_file"),
                                "heartbeatIntervalMs", 15_000,
                                "clientTimestamp", "2026-06-17T00:00:00Z",
                                "runtime", Map.of("kind", "webcontainer"))));

        JsonRpcErrorResponse response = assertInstanceOf(JsonRpcErrorResponse.class, responses.get(0));
        assertEquals(JsonRpcErrorCodes.INVALID_PARAMS, response.error().code());
    }

    @Test
    void executorHeartbeatUpdatesLastHeartbeatAt() {
        toolRpcRouter.handle(
                session,
                new JsonRpcRequest(
                        JsonRpcCodec.VERSION,
                        JsonRpcId.of("ready-3"),
                        ToolRpcMethods.EXECUTOR_READY,
                        readyParams()));
        BrowserExecutorRegistry.BrowserExecutorConnection connection = browserExecutorRegistry.findByRunId("run-1")
                .orElseThrow();
        var previousHeartbeat = connection.getLastHeartbeatAt();

        toolRpcRouter.handle(
                session,
                new JsonRpcNotification(
                        JsonRpcCodec.VERSION,
                        ToolRpcMethods.EXECUTOR_HEARTBEAT,
                        Map.of(
                                "runId", "run-1",
                                "executorId", "executor-1",
                                "sequence", 1,
                                "clientTimestamp", "2026-06-17T00:00:05Z")));

        assertTrue(connection.getLastHeartbeatAt().compareTo(previousHeartbeat) >= 0);
    }

    @Test
    void toolProgressAppendsProgressOnly() {
        toolRpcRouter.handle(
                session,
                new JsonRpcNotification(
                        JsonRpcCodec.VERSION,
                        ToolRpcMethods.TOOL_PROGRESS,
                        Map.of(
                                "commandId", "command-1",
                                "runId", "run-1",
                                "stepIndex", 1,
                                "toolCallId", "tool-call-1",
                                "toolName", "project_run_command",
                                "stream", "stdout",
                                "sequence", 1,
                                "delta", "build complete")));

        ToolProgressBuffer.ProgressTail progressTail = toolProgressBuffer.drain("command-1");
        assertEquals("build complete", progressTail.stdoutTail());
        assertTrue(toolResultIngestor.ingested.isEmpty());
    }

    @Test
    void successResponseIngestsFinalResult() {
        toolRpcRouter.handle(
                session,
                new JsonRpcSuccessResponse(
                        JsonRpcCodec.VERSION,
                        JsonRpcId.of("command-1"),
                        Map.of(
                                "commandId", "command-1",
                                "runId", "run-1",
                                "stepIndex", 1,
                                "toolCallId", "tool-call-1",
                                "toolName", "project_write_file",
                                "status", "success",
                                "summary", "ok",
                                "data", Map.of("filePath", "src/App.tsx"))));

        assertEquals(1, toolResultIngestor.ingested.size());
        assertEquals("command-1", toolResultIngestor.ingested.get(0).getCommandId());
        assertEquals("command-1", toolResultIngestor.ingested.get(0).getResponseId());
    }

    @Test
    void errorResponseIngestsFinalResult() {
        toolRpcRouter.handle(
                session,
                new JsonRpcErrorResponse(
                        JsonRpcCodec.VERSION,
                        JsonRpcId.of("command-2"),
                        new JsonRpcErrorObject(
                                -32010,
                                "Command failed",
                                Map.of(
                                        "commandId", "command-2",
                                        "runId", "run-1",
                                        "stepIndex", 1,
                                        "toolCallId", "tool-call-2",
                                        "toolName", "project_run_command",
                                        "errorCode", "COMMAND_EXIT_NONZERO",
                                        "summary", "failed"))));

        assertEquals(1, toolResultIngestor.ingested.size());
        assertEquals("command-2", toolResultIngestor.ingested.get(0).getCommandId());
        assertEquals("error", toolResultIngestor.ingested.get(0).getToolResult().getStatus());
    }

    @Test
    void unknownMethodReturnsMethodNotFound() {
        List<JsonRpcOutboundMessage> responses = toolRpcRouter.handle(
                session,
                new JsonRpcRequest(
                        JsonRpcCodec.VERSION,
                        JsonRpcId.of("req-unknown"),
                        "tool/unknown",
                        Map.of()));

        JsonRpcErrorResponse response = assertInstanceOf(JsonRpcErrorResponse.class, responses.get(0));
        assertEquals(JsonRpcErrorCodes.METHOD_NOT_FOUND, response.error().code());
    }

    @Test
    void malformedNotificationIsRejected() {
        assertThrows(
                InvalidRequestException.class,
                () -> toolRpcRouter.handle(
                        session,
                        new JsonRpcNotification(
                                JsonRpcCodec.VERSION,
                                ToolRpcMethods.TOOL_PROGRESS,
                                Map.of("runId", "run-1"))));
    }

    private Map<String, Object> readyParams() {
        return Map.of(
                "protocolVersion", 1,
                "runId", "run-1",
                "executorId", "executor-1",
                "supportedTools", List.of("project_write_file", "project_read_file", "project_run_command"),
                "heartbeatIntervalMs", 15_000,
                "clientTimestamp", "2026-06-17T00:00:00Z",
                "runtime", Map.of("kind", "webcontainer"));
    }

    private static class RecordingToolResultIngestor implements ToolResultIngestor {

        private final List<ToolRpcFinalCommand> ingested = new ArrayList<>();

        @Override
        public ToolResultIngestResult ingest(ToolRpcFinalCommand command) {
            ingested.add(command);
            return ToolResultIngestResult.builder()
                    .status(ToolResultIngestStatus.COMPLETED)
                    .commandId(command.getCommandId())
                    .runId(command.getRunId())
                    .stepIndex(command.getStepIndex())
                    .toolCallId(command.getToolCallId())
                    .toolName(command.getToolName())
                    .build();
        }

        @Override
        public ToolResultIngestResult ingestSynthetic(ToolRpcFinalCommand command) {
            return ingest(command);
        }

        @Override
        public ToolResultIngestResult timeout(ToolRpcDispatchedCommand command) {
            ToolRpcFinalCommand timedOut = ToolRpcFinalCommand.builder()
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
                            .summary("timeout")
                            .build())
                    .source(ToolRpcFinalCommand.Source.TIMED_OUT)
                    .build();
            return ingest(timedOut);
        }

        @Override
        public ToolResultIngestResult disconnect(ToolRpcDispatchedCommand command) {
            ToolRpcFinalCommand disconnected = ToolRpcFinalCommand.builder()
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
                            .summary("disconnected")
                            .errorCode("EXECUTOR_DISCONNECTED")
                            .build())
                    .source(ToolRpcFinalCommand.Source.DISCONNECTED)
                    .build();
            return ingest(disconnected);
        }
    }
}
