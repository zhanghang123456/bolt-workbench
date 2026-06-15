package com.bolt.workbench.backend.modules.chat.application.react.loop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.modules.chat.application.continuation.ChatContinuationOrchestrator;
import com.bolt.workbench.backend.modules.chat.application.react.AgentToolResultMessageAssembler;
import com.bolt.workbench.backend.modules.chat.application.react.AgentStepStopPolicy;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSession;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.application.tool.ToolCallFailureCategory;
import com.bolt.workbench.backend.modules.chat.application.tool.ToolCallFailureResult;
import com.bolt.workbench.backend.modules.chat.application.usage.ChatUsageAccumulator;
import com.bolt.workbench.backend.modules.chat.application.usage.DefaultChatUsageAccumulator;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.chat.domain.role.ChatMessageRole;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEventType;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamV2Mapper;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

class DefaultReActLoopRunnerTest {

    @Test
    void shouldResumeNextStepAfterSyntheticToolResultWithoutWaiting() {
        DefaultReActLoopRunner runner = new DefaultReActLoopRunner(
                new ChatStreamV2Mapper(),
                new AgentToolResultMessageAssembler(new ObjectMapper()),
                new AgentStepStopPolicy(),
                new DefaultChatUsageAccumulator());
        AtomicInteger preparedCalls = new AtomicInteger();
        LlmCallApplicationService.PreparedExecution preparedExecution = LlmCallApplicationService.PreparedExecution.builder().build();
        ChatExecutionState executionState = ChatExecutionState.builder().build();
        AgentRunSession runSession = new AgentRunSession("run-1", 5);

        ReActExecutionContext context = ReActExecutionContext.builder()
                .traceId("trace-1")
                .executionState(executionState)
                .runSession(runSession)
                .initialMessages(List.of(new ChatMessage(null, ChatMessageRole.USER, "build it", List.of(), List.of(), List.of(), null)))
                .initialPreparedExecution(preparedExecution)
                .preparedExecutionFactory(messages -> {
                    preparedCalls.incrementAndGet();
                    return preparedExecution;
                })
                .llmStreamFactory(ignored -> {
                    if (preparedCalls.get() == 0) {
                        return Flux.just(
                                LlmStreamEvent.toolCallStarted("call-1", 0, "project_write_file"),
                                LlmStreamEvent.toolCallArgumentsDelta("call-1", 0, "project_write_file", "{\"filePath\":\"bad\""),
                                LlmStreamEvent.toolCallCompleted("call-1", 0, "project_write_file", "{\"filePath\":\"bad\"}"));
                    }
                    return Flux.just(LlmStreamEvent.textDelta("done"), LlmStreamEvent.finish("stop"));
                })
                .continuationPlanner(messages -> new ChatContinuationOrchestrator.ContinuationPlan(
                        false,
                        false,
                        messages))
                .supplementalEventMapper(event -> List.of())
                .autoObservationFailureExtractor(event -> event.getType() == LlmStreamEvent.Type.TOOL_CALL_COMPLETED
                        ? ToolCallFailureResult.builder()
                                .category(ToolCallFailureCategory.INPUT_SCHEMA_ERROR)
                                .toolCallId("call-1")
                                .toolName("project_write_file")
                                .errorCode("TOOL_ARGUMENTS_INVALID")
                                .message("invalid")
                                .build()
                        : null)
                .cancellationSignalSupplier(Flux::never)
                .build();

        List<ChatStreamEventType> eventTypes = runner.run(context)
                .map(ChatStreamEvent::getType)
                .collectList()
                .block();

        assertEquals(1, preparedCalls.get());
        assertTrue(eventTypes.contains(ChatStreamEventType.AGENT_STEP_STARTED));
        assertTrue(eventTypes.contains(ChatStreamEventType.AGENT_STEP_OBSERVED));
        assertTrue(eventTypes.contains(ChatStreamEventType.MESSAGE_DELTA));
        assertTrue(eventTypes.contains(ChatStreamEventType.AGENT_STEP_COMPLETED));
        assertTrue(eventTypes.stream().noneMatch(type -> type == ChatStreamEventType.AGENT_STEP_WAITING_OBSERVATION));
    }
}
