package com.bolt.workbench.backend.modules.chat.application.react.orchestration;

import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.continuation.ChatContinuationOrchestrator;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSession;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.application.tool.ToolCallFailureResult;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent;
import java.time.Duration;
import java.util.List;
import java.util.function.Function;
import java.util.function.Consumer;
import java.util.function.Supplier;
import lombok.Builder;
import lombok.Getter;
import reactor.core.publisher.Flux;

/**
 * 把 ReAct 主循环所需依赖打包成上下文，避免 orchestrator 反向耦合 DefaultChatApplicationService。
 */
@Getter
@Builder
public class ChatReactExecutionContext {

    private String traceId;
    private ChatExecutionCommand command;
    private ChatExecutionState executionState;
    private AgentRunSession runSession;
    private List<ChatMessage> initialMessages;
    private Duration observationTimeout;
    private Function<List<ChatMessage>, LlmCallApplicationService.PreparedExecution> preparedExecutionFactory;
    private Function<LlmCallApplicationService.PreparedExecution, Flux<LlmStreamEvent>> llmStreamFactory;
    private Function<List<ChatMessage>, ChatContinuationOrchestrator.ContinuationPlan> continuationPlanner;
    private Function<LlmStreamEvent, List<ChatStreamEvent>> supplementalEventMapper;
    private Function<LlmStreamEvent, ToolCallFailureResult> autoObservationFailureExtractor;
    private Consumer<String> stopReasonRecorder;
    private Supplier<Flux<Long>> cancellationSignalSupplier;
}
