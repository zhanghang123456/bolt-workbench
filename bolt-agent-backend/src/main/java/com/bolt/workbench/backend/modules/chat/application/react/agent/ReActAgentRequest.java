package com.bolt.workbench.backend.modules.chat.application.react.agent;

import com.bolt.workbench.backend.modules.chat.application.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.continuation.ChatContinuationOrchestrator;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;
import lombok.Builder;
import lombok.Getter;
import reactor.core.publisher.Flux;

@Getter
@Builder
public class ReActAgentRequest {

    private String traceId;
    private ChatExecutionCommand command;
    private ChatExecutionState executionState;
    private List<ChatMessage> initialMessages;
    private LlmCallApplicationService.PreparedExecution initialPreparedExecution;
    private Function<List<ChatMessage>, LlmCallApplicationService.PreparedExecution> preparedExecutionFactory;
    private Function<LlmCallApplicationService.PreparedExecution, Flux<LlmStreamEvent>> llmStreamFactory;
    private Function<List<ChatMessage>, ChatContinuationOrchestrator.ContinuationPlan> continuationPlanner;
    private Supplier<Flux<Long>> cancellationSignalSupplier;
}
