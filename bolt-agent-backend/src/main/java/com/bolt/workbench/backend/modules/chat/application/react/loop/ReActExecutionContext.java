package com.bolt.workbench.backend.modules.chat.application.react.loop;

import com.bolt.workbench.backend.modules.chat.application.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.continuation.ChatContinuationOrchestrator;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSession;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolCommandDispatcher;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolResultIngestor;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.application.tool.ToolCallFailureResult;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import lombok.Builder;
import lombok.Getter;
import reactor.core.publisher.Flux;

@Getter
@Builder
public class ReActExecutionContext {

    private String traceId;
    private ChatExecutionCommand command;
    private ChatExecutionState executionState;
    private AgentRunSession runSession;
    private List<ChatMessage> initialMessages;
    private LlmCallApplicationService.PreparedExecution initialPreparedExecution;
    private Duration observationTimeout;
    private Function<List<ChatMessage>, LlmCallApplicationService.PreparedExecution> preparedExecutionFactory;
    private Function<LlmCallApplicationService.PreparedExecution, Flux<LlmStreamEvent>> llmStreamFactory;
    private Function<List<ChatMessage>, ChatContinuationOrchestrator.ContinuationPlan> continuationPlanner;
    private Function<LlmStreamEvent, List<ChatStreamEvent>> supplementalEventMapper;
    private Function<LlmStreamEvent, ToolCallFailureResult> autoObservationFailureExtractor;
    private ToolCommandDispatcher toolCommandDispatcher;
    private ToolResultIngestor toolResultIngestor;
    private Consumer<String> stopReasonRecorder;
    private Supplier<Flux<Long>> cancellationSignalSupplier;
    @Builder.Default
    private Map<String, ToolCallFailureResult> syntheticFailuresByToolCallId = Map.of();
}
