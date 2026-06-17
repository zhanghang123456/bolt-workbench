package com.bolt.workbench.backend.modules.chat.application.react.agent;

import com.bolt.workbench.backend.modules.chat.application.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.react.loop.ReActExecutionContext;
import com.bolt.workbench.backend.modules.chat.application.react.loop.ReActLoopRunner;
import com.bolt.workbench.backend.modules.chat.application.react.projectaction.ReActProjectActionBridge;
import com.bolt.workbench.backend.modules.chat.application.react.projectaction.ReActProjectActionSession;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSession;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSessionRegistry;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolCommandDispatcher;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolResultIngestor;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

@Service
@RequiredArgsConstructor
public class DefaultReActAgent implements ReActAgent {

    static final int DEFAULT_REACT_MAX_LLM_STEPS = 50;
    private static final Duration DEFAULT_OBSERVATION_TIMEOUT = Duration.ofMinutes(5);

    private final ReActLoopRunner reActLoopRunner;
    private final AgentRunSessionRegistry agentRunSessionRegistry;
    private final ReActProjectActionBridge reActProjectActionBridge;
    private final ToolCommandDispatcher toolCommandDispatcher;
    private final ToolResultIngestor toolResultIngestor;

    @Override
    public Flux<ChatStreamEvent> run(ReActAgentRequest request) {
        String runId = resolveRunId(request.getExecutionState());
        String runKey = runId == null ? request.getTraceId() : runId;
        int maxSteps = resolveReactMaxSteps(request.getCommand());
        AgentRunSession session = agentRunSessionRegistry.create(runKey, maxSteps);
        ReActProjectActionSession projectActionSession = reActProjectActionBridge.open(
                request.getTraceId(),
                runId,
                request.getExecutionState());
        Map<String, com.bolt.workbench.backend.modules.chat.application.tool.ToolCallFailureResult> syntheticFailuresByToolCallId =
                new LinkedHashMap<>();
        ReActExecutionContext reactExecutionContext = ReActExecutionContext.builder()
                .traceId(request.getTraceId())
                .command(request.getCommand())
                .executionState(request.getExecutionState())
                .runSession(session)
                .initialMessages(request.getInitialMessages())
                .initialPreparedExecution(request.getInitialPreparedExecution())
                .observationTimeout(DEFAULT_OBSERVATION_TIMEOUT)
                .preparedExecutionFactory(request.getPreparedExecutionFactory())
                .llmStreamFactory(request.getLlmStreamFactory())
                .continuationPlanner(request.getContinuationPlanner())
                .supplementalEventMapper(projectActionSession::onLlmStreamEvent)
                .autoObservationFailureExtractor(event -> {
                    var failure = projectActionSession.takeAutoObservationFailure(event);
                    if (failure != null) {
                        String toolCallId = failure.getToolCallId() == null ? failure.getActionId() : failure.getToolCallId();
                        if (toolCallId != null) {
                            syntheticFailuresByToolCallId.put(toolCallId, failure);
                        }
                    }
                    return failure;
                })
                .toolCommandDispatcher(toolCommandDispatcher)
                .toolResultIngestor(toolResultIngestor)
                .stopReasonRecorder(request.getExecutionState()::setReactStopReason)
                .cancellationSignalSupplier(request.getCancellationSignalSupplier())
                .syntheticFailuresByToolCallId(syntheticFailuresByToolCallId)
                .build();
        return reActLoopRunner.run(reactExecutionContext)
                .doFinally(signalType -> agentRunSessionRegistry.remove(runKey));
    }

    public static int resolveReactMaxSteps(ChatExecutionCommand command) {
        if (command != null && command.getMaxLlmSteps() != null && command.getMaxLlmSteps() > 0) {
            return command.getMaxLlmSteps();
        }
        return DEFAULT_REACT_MAX_LLM_STEPS;
    }

    private String resolveRunId(ChatExecutionState executionState) {
        if (executionState == null || executionState.getRunId() == null || executionState.getRunId().asLong() == null) {
            return null;
        }
        return String.valueOf(executionState.getRunId().asLong());
    }
}
