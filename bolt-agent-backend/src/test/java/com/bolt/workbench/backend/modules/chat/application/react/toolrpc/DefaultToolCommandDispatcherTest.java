package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.common.jsonrpc.JsonRpcCodec;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcRequest;
import com.bolt.workbench.backend.modules.chat.application.react.loop.ReActExecutionContext;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSession;
import com.bolt.workbench.backend.modules.llm.domain.LlmToolCall;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptors;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DefaultToolCommandDispatcherTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final JsonRpcCodec jsonRpcCodec = new JsonRpcCodec(objectMapper);
    private final ToolRpcRequestFactory toolRpcRequestFactory = new ToolRpcRequestFactory();
    private final InMemoryBrowserExecutorRegistry browserExecutorRegistry = new InMemoryBrowserExecutorRegistry();
    private final ToolArgumentValidator toolArgumentValidator = mock(ToolArgumentValidator.class);
    private final RecordingTimeoutScheduler timeoutScheduler = new RecordingTimeoutScheduler();
    private final ToolProgressBuffer toolProgressBuffer = new ToolProgressBuffer();
    private final ToolResultIngestor toolResultIngestor = new NoopToolResultIngestor();
    private final DefaultToolCommandDispatcher dispatcher = new DefaultToolCommandDispatcher(
            browserExecutorRegistry,
            toolArgumentValidator,
            jsonRpcCodec,
            toolRpcRequestFactory,
            toolResultIngestor,
            timeoutScheduler,
            toolProgressBuffer,
            Duration.ofMillis(50));

    private final List<String> emittedPayloads = new ArrayList<>();
    private ReActExecutionContext context;

    @BeforeEach
    void setUp() {
        AgentRunSession runSession = new AgentRunSession("run-1", 5);
        context = ReActExecutionContext.builder()
                .runSession(runSession)
                .build();
        when(toolArgumentValidator.validate(any())).thenAnswer(invocation -> {
            LlmToolCall toolCall = invocation.getArgument(0);
            return switch (toolCall.getToolName()) {
                case "project_write_file" -> ToolArgumentValidationResult.accepted(Map.of(
                        "filePath", "src/App.tsx",
                        "content", "hello"));
                case "project_read_file" -> ToolArgumentValidationResult.accepted(Map.of(
                        "filePath", "src/App.tsx"));
                case "project_run_command" -> ToolArgumentValidationResult.accepted(Map.of(
                        "command", "npm run build"));
                default -> ToolArgumentValidationResult.rejected("TOOL_ARGUMENTS_INVALID", "Unsupported tool");
            };
        });
        browserExecutorRegistry.register(
                "session-1",
                readyParams(),
                emittedPayloads::add);
        emittedPayloads.clear();
        timeoutScheduler.scheduled.clear();
    }

    @Test
    void dispatchProjectWriteFileEmitsToolExecuteJsonRpcRequest() {
        PendingToolCommandRegistry pendingRegistry = new PendingToolCommandRegistry("run-1");
        ToolCommandDispatchResult result = dispatcher.dispatch(context, 1, List.of(toolCall(
                "call-write",
                ProjectActionToolDescriptors.PROJECT_WRITE_FILE,
                "{\"filePath\":\"src/App.tsx\",\"content\":\"hello\"}")), Map.of(), pendingRegistry).block();

        assertEquals(1, result.getWebsocketCommands().size());
        assertEquals(1, emittedPayloads.size());
        JsonRpcRequest request = (JsonRpcRequest) jsonRpcCodec.decode(emittedPayloads.get(0));
        assertEquals(ToolRpcMethods.TOOL_EXECUTE, request.method());
        assertEquals("project_write_file", objectMapper.convertValue(request.params(), Map.class).get("toolName"));
        assertEquals(1, timeoutScheduler.scheduled.size());
        assertEquals(1, pendingRegistry.activePendingCommands(1).size());
        assertTrue(result.getDisconnectSubscription() != ToolRpcDisconnectSubscription.NOOP);
    }

    @Test
    void dispatchProjectReadFileEmitsToolExecuteJsonRpcRequest() {
        PendingToolCommandRegistry pendingRegistry = new PendingToolCommandRegistry("run-1");
        ToolCommandDispatchResult result = dispatcher.dispatch(context, 1, List.of(toolCall(
                "call-read",
                "project_read_file",
                "{\"filePath\":\"src/App.tsx\"}")), Map.of(), pendingRegistry).block();

        assertEquals(1, result.getWebsocketCommands().size());
        JsonRpcRequest request = (JsonRpcRequest) jsonRpcCodec.decode(emittedPayloads.get(0));
        assertEquals("project_read_file", objectMapper.convertValue(request.params(), Map.class).get("toolName"));
    }

    @Test
    void dispatchProjectRunCommandEmitsToolExecuteJsonRpcRequest() {
        PendingToolCommandRegistry pendingRegistry = new PendingToolCommandRegistry("run-1");
        ToolCommandDispatchResult result = dispatcher.dispatch(context, 1, List.of(toolCall(
                "call-run",
                ProjectActionToolDescriptors.PROJECT_RUN_COMMAND,
                "{\"command\":\"npm run build\"}")), Map.of(), pendingRegistry).block();

        assertEquals(1, result.getWebsocketCommands().size());
        JsonRpcRequest request = (JsonRpcRequest) jsonRpcCodec.decode(emittedPayloads.get(0));
        assertEquals("project_run_command", objectMapper.convertValue(request.params(), Map.class).get("toolName"));
    }

    @Test
    void unsupportedToolProducesImmediateFailure() {
        PendingToolCommandRegistry pendingRegistry = new PendingToolCommandRegistry("run-1");
        ToolCommandDispatchResult result = dispatcher.dispatch(context, 1, List.of(toolCall(
                "call-unknown",
                "project_unknown_tool",
                "{}")), Map.of(), pendingRegistry).block();

        assertEquals(1, result.getImmediateFinalCommands().size());
        assertEquals("error", result.getImmediateFinalCommands().get(0).getToolResult().getStatus());
        assertTrue(emittedPayloads.isEmpty());
    }

    @Test
    void executorNotReadyProducesImmediateFailure() {
        InMemoryBrowserExecutorRegistry emptyRegistry = new InMemoryBrowserExecutorRegistry();
        DefaultToolCommandDispatcher localDispatcher = new DefaultToolCommandDispatcher(
                emptyRegistry,
            toolArgumentValidator,
            jsonRpcCodec,
            toolRpcRequestFactory,
            toolResultIngestor,
            timeoutScheduler,
            toolProgressBuffer,
            Duration.ofMillis(50));
        PendingToolCommandRegistry pendingRegistry = new PendingToolCommandRegistry("run-1");

        ToolCommandDispatchResult result = localDispatcher.dispatch(context, 1, List.of(toolCall(
                "call-write",
                ProjectActionToolDescriptors.PROJECT_WRITE_FILE,
                "{\"filePath\":\"src/App.tsx\",\"content\":\"hello\"}")), Map.of(), pendingRegistry).block();

        assertFalse(result.hasWebSocketCommands());
        assertEquals(1, result.getImmediateFinalCommands().size());
        assertEquals("TOOL_RPC_EXECUTOR_READY_TIMEOUT", result.getImmediateFinalCommands().get(0).getToolResult().getErrorCode());
    }

    @Test
    void dispatchWaitsForExecutorReadyRegistration() {
        InMemoryBrowserExecutorRegistry delayedRegistry = new InMemoryBrowserExecutorRegistry();
        DefaultToolCommandDispatcher delayedDispatcher = new DefaultToolCommandDispatcher(
                delayedRegistry,
                toolArgumentValidator,
                jsonRpcCodec,
                toolRpcRequestFactory,
                toolResultIngestor,
                timeoutScheduler,
                toolProgressBuffer,
                Duration.ofSeconds(1));
        PendingToolCommandRegistry pendingRegistry = new PendingToolCommandRegistry("run-1");

        var future = delayedDispatcher.dispatch(context, 1, List.of(toolCall(
                "call-write",
                ProjectActionToolDescriptors.PROJECT_WRITE_FILE,
                "{\"filePath\":\"src/App.tsx\",\"content\":\"hello\"}")), Map.of(), pendingRegistry).toFuture();

        assertFalse(future.isDone());

        delayedRegistry.register("session-late", readyParams(), emittedPayloads::add);
        ToolCommandDispatchResult result = future.join();

        assertEquals(1, result.getWebsocketCommands().size());
        assertEquals(1, emittedPayloads.size());
    }

    private LlmToolCall toolCall(String toolCallId, String toolName, String argumentsJson) {
        return LlmToolCall.builder()
                .toolCallId(toolCallId)
                .toolName(toolName)
                .argumentsJson(argumentsJson)
                .build();
    }

    private com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto.ExecutorReadyParams readyParams() {
        return com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto.ExecutorReadyParams.builder()
                .protocolVersion(1)
                .runId("run-1")
                .executorId("executor-1")
                .supportedTools(List.of("project_write_file", "project_read_file", "project_run_command"))
                .heartbeatIntervalMs(15_000)
                .clientTimestamp("2026-06-17T00:00:00Z")
                .runtime(com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto.ExecutorReadyParams.RuntimeInfo.builder()
                        .kind("webcontainer")
                        .build())
                .build();
    }

    private static class RecordingTimeoutScheduler implements ToolCommandTimeoutScheduler {

        private final List<String> scheduled = new ArrayList<>();

        @Override
        public void schedule(ToolRpcDispatchedCommand command, Runnable callback) {
            scheduled.add(command.getCommandId());
        }

        @Override
        public void cancel(String commandId) {
        }
    }

    private static class NoopToolResultIngestor implements ToolResultIngestor {

        @Override
        public ToolResultIngestResult ingest(ToolRpcFinalCommand command) {
            return ToolResultIngestResult.builder().status(ToolResultIngestStatus.COMPLETED).build();
        }

        @Override
        public ToolResultIngestResult ingestSynthetic(ToolRpcFinalCommand command) {
            return ToolResultIngestResult.builder().status(ToolResultIngestStatus.COMPLETED).build();
        }

        @Override
        public ToolResultIngestResult timeout(ToolRpcDispatchedCommand command) {
            return ToolResultIngestResult.builder().status(ToolResultIngestStatus.COMPLETED).build();
        }

        @Override
        public ToolResultIngestResult disconnect(ToolRpcDispatchedCommand command) {
            return ToolResultIngestResult.builder().status(ToolResultIngestStatus.COMPLETED).build();
        }
    }
}
