package com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j;

import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.LlmTextResult;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.CompleteToolCall;
import dev.langchain4j.model.chat.response.PartialThinking;
import dev.langchain4j.model.chat.response.PartialToolCall;
import dev.langchain4j.model.openai.OpenAiChatRequestParameters;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import dev.langchain4j.model.output.FinishReason;
import dev.langchain4j.model.output.TokenUsage;
import org.junit.jupiter.api.Test;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LangChain4jStreamingLlmExecutorTest {

    private final LangChain4jStreamingLlmExecutor executor =
            new LangChain4jStreamingLlmExecutor(new LangChain4jMessageMapper(), new LangChain4jResponseMapper());

    /**
     * 验证 partial token 会按原顺序进入 Flux，且空 token 会被过滤。
     */
    @Test
    void shouldEmitTokensInOrderAndComplete() {
        Flux<String> tokens = executor.execute(preparedExecution((request, handler) -> {
            handler.onPartialResponse("");
            handler.onPartialResponse("hel");
            handler.onPartialResponse("lo");
            handler.onCompleteResponse(completeResponse());
        }));

        StepVerifier.create(tokens)
                .expectNext("hel", "lo")
                .verifyComplete();
    }

    /**
     * completion 回调应拿到 finishReason 和 usage，供 chat 路径在不改 token API 的前提下聚合终态。
     */
    @Test
    void shouldPublishCompletionMetadataToObserver() {
        AtomicReference<LlmTextResult> completionRef = new AtomicReference<>();

        Flux<String> tokens = executor.execute(
                preparedExecution((request, handler) -> handler.onCompleteResponse(completeResponse())),
                completionRef::set);

        StepVerifier.create(tokens).verifyComplete();
        assertEquals("STOP", completionRef.get().getFinishReason());
        assertEquals(33, completionRef.get().getUsage().getTotalTokens());
    }

    /**
     * 验证错误会透传到下游，且终止后的额外回调不会继续污染流。
     */
    @Test
    void shouldPropagateErrorAndIgnoreSignalsAfterTermination() {
        IllegalStateException error = new IllegalStateException("boom");
        Flux<String> tokens = executor.execute(preparedExecution((request, handler) -> {
            handler.onPartialResponse("first");
            handler.onError(error);
            handler.onPartialResponse("late");
            handler.onCompleteResponse(completeResponse());
        }));

        StepVerifier.create(tokens)
                .expectNext("first")
                .expectErrorSatisfies(throwable -> org.junit.jupiter.api.Assertions.assertSame(error, throwable))
                .verify();
    }

    /**
     * 验证取消订阅后，即使 LangChain4j 继续回调也不会再向下游写出。
     */
    @Test
    void shouldIgnoreCallbacksAfterCancellation() {
        AtomicReference<StreamingChatResponseHandler> handlerRef = new AtomicReference<>();
        Flux<String> tokens = executor.execute(preparedExecution((request, handler) -> handlerRef.set(handler)));
        List<String> received = new ArrayList<>();
        AtomicReference<Throwable> errorRef = new AtomicReference<>();

        Disposable subscription = tokens.subscribe(received::add, errorRef::set);
        subscription.dispose();

        handlerRef.get().onPartialResponse("late");
        handlerRef.get().onError(new IllegalStateException("ignored"));
        handlerRef.get().onCompleteResponse(completeResponse());

        assertTrue(subscription.isDisposed());
        assertEquals(List.of(), received);
        assertNull(errorRef.get());
    }

    /**
     * T07 Block 8：验证新重载 同时预留 toolCallConsumer 接口，且现有 token / completion 行为不变；
     * 本轮 toolCallConsumer 仅作占位，不被调用以防场景未接入时反向污染 chat token 路径。
     */
    @Test
    void shouldExposeToolCallConsumerOverloadWithoutChangingTokenBehavior() {
        AtomicReference<LlmTextResult> completionRef = new AtomicReference<>();
        List<NativeToolCallEvent> toolCalls = new ArrayList<>();

        Flux<String> tokens = executor.execute(
                preparedExecution((request, handler) -> {
                    handler.onPartialResponse("hi");
                    handler.onCompleteResponse(completeResponse());
                }),
                completionRef::set,
                toolCalls::add);

        StepVerifier.create(tokens).expectNext("hi").verifyComplete();
        assertEquals("STOP", completionRef.get().getFinishReason());
        assertTrue(toolCalls.isEmpty());
    }

    /**
     * T07 Block 8 / Block B：验证终态响应里的 ToolExecutionRequest 会逐条被映射为 NativeToolCallEvent
     * 并通过 toolCallConsumer 派发，且只在 token / completion 轮面不变的前提下生效。
     */
    @Test
    void shouldDispatchToolCallsFromCompleteResponse() {
        AtomicReference<LlmTextResult> completionRef = new AtomicReference<>();
        List<NativeToolCallEvent> toolCalls = new ArrayList<>();
        List<ToolExecutionRequest> requests = List.of(
                ToolExecutionRequest.builder().id("call-1").name("search").arguments("{\"q\":\"hi\"}").build(),
                ToolExecutionRequest.builder().id("call-2").name("get_weather").arguments("{}").build());

        Flux<String> tokens = executor.execute(
                preparedExecution((request, handler) -> {
                    handler.onPartialResponse("answer");
                    handler.onCompleteResponse(completeResponseWithToolCalls(requests));
                }),
                completionRef::set,
                toolCalls::add);

        StepVerifier.create(tokens).expectNext("answer").verifyComplete();
        assertEquals("STOP", completionRef.get().getFinishReason());
        assertEquals(2, toolCalls.size());
        assertEquals("call-1", toolCalls.get(0).toolCallId());
        assertEquals("search", toolCalls.get(0).toolName());
        assertEquals("{\"q\":\"hi\"}", toolCalls.get(0).argumentsJson());
        assertEquals("call-2", toolCalls.get(1).toolCallId());
        assertEquals("get_weather", toolCalls.get(1).toolName());
        assertEquals("{}", toolCalls.get(1).argumentsJson());
    }

    /**
     * typed SSE v2 结构化事件路径必须直接产出 reasoning delta、tool call delta/complete、usage 与 finish。
     */
    @Test
    void shouldEmitStructuredStreamingEvents() {
        AtomicReference<LlmTextResult> completionRef = new AtomicReference<>();

        Flux<com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent> events = executor.executeEvents(
                preparedExecution((request, handler) -> {
                    handler.onPartialResponse("answer");
                    handler.onPartialThinking(new PartialThinking("think"));
                    handler.onPartialToolCall(PartialToolCall.builder()
                            .index(0)
                            .id("tool-1")
                            .name("project_write_file")
                            .partialArguments("{\"filePath\":\"src/App.tsx\"")
                            .build());
                    handler.onCompleteToolCall(new CompleteToolCall(
                            0,
                            ToolExecutionRequest.builder()
                                    .id("tool-1")
                                    .name("project_write_file")
                                    .arguments("{\"filePath\":\"src/App.tsx\",\"content\":\"hi\"}")
                                    .build()));
                    handler.onCompleteResponse(completeResponseWithToolCalls(List.of(
                            ToolExecutionRequest.builder()
                                    .id("tool-1")
                                    .name("project_write_file")
                                    .arguments("{\"filePath\":\"src/App.tsx\",\"content\":\"hi\"}")
                                    .build())));
                }),
                completionRef::set);

        List<com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent> collected = events.collectList().block();

        assertEquals(com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent.Type.TEXT_DELTA, collected.get(0).getType());
        assertEquals(com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent.Type.REASONING_DELTA, collected.get(1).getType());
        assertEquals(com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent.Type.TOOL_CALL_STARTED, collected.get(2).getType());
        assertEquals(com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent.Type.TOOL_CALL_ARGUMENTS_DELTA, collected.get(3).getType());
        assertEquals(com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent.Type.TOOL_CALL_COMPLETED, collected.get(4).getType());
        assertEquals(com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent.Type.USAGE, collected.get(5).getType());
        assertEquals(com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent.Type.FINISH, collected.get(6).getType());
        assertEquals("STOP", completionRef.get().getFinishReason());
    }


    /**
     * 问题 1 观测断言：确认 executor 真实交给 StreamingChatModel 的 ChatRequest 携带 native tools。
     */
    @Test
    void shouldPassNativeToolSpecificationsToStreamingModelRequest() {
        ToolSpecification writeFile = ToolSpecification.builder().name("project_write_file").description("write").build();
        ToolSpecification runCommand = ToolSpecification.builder().name("project_run_command").description("run").build();
        AtomicReference<ChatRequest> requestRef = new AtomicReference<>();

        Flux<String> tokens = executor.execute(preparedExecution(
                (request, handler) -> {
                    requestRef.set(request);
                    handler.onCompleteResponse(completeResponse());
                },
                LlmExecutionOptions.builder()
                        .streamOutput(true)
                        .nativeToolMode(true)
                        .toolSpecifications(List.of(writeFile, runCommand))
                        .build(),
                new ModelSelection("Deepseek", "deepseek-v4-flash")));

        StepVerifier.create(tokens).verifyComplete();
        assertEquals(2, requestRef.get().toolSpecifications().size());
        assertEquals("project_write_file", requestRef.get().toolSpecifications().get(0).name());
        assertEquals("project_run_command", requestRef.get().toolSpecifications().get(1).name());
        OpenAiChatRequestParameters parameters = (OpenAiChatRequestParameters) requestRef.get().parameters();
        assertEquals(2, parameters.toolSpecifications().size());
        assertEquals("project_write_file", parameters.toolSpecifications().get(0).name());
        assertEquals("project_run_command", parameters.toolSpecifications().get(1).name());
    }

    /**
     * 统一构造最小 PreparedExecution，保证测试覆盖现有桥接入口。
     */
    private LlmCallApplicationService.PreparedExecution preparedExecution(StreamingScenario scenario) {
        return preparedExecution(
                scenario,
                LlmExecutionOptions.builder().streamOutput(true).build(),
                new ModelSelection("OpenAI", "gpt-4o"));
    }

    private LlmCallApplicationService.PreparedExecution preparedExecution(
            StreamingScenario scenario,
            LlmExecutionOptions options,
            ModelSelection modelSelection) {
        StreamingChatModel streamingChatModel = new StreamingChatModel() {
            @Override
            public void chat(ChatRequest chatRequest, StreamingChatResponseHandler handler) {
                scenario.accept(chatRequest, handler);
            }
        };
        return LlmCallApplicationService.PreparedExecution.builder()
                .prompt(LlmPrompt.singleUserMessage("system", "hello"))
                .options(options)
                .bridge(LlmCallApplicationService.ResolvedModelBridge.builder()
                        .modelSelection(modelSelection)
                        .streamingChatModel(streamingChatModel)
                        .build())
                .build();
    }

    /**
     * 统一生成合法的完成响应，避免测试夹具误触发 LangChain4j 参数校验。
     */
    private ChatResponse completeResponse() {
        return ChatResponse.builder()
                .aiMessage(AiMessage.from(""))
                .finishReason(FinishReason.STOP)
                .tokenUsage(new TokenUsage(11, 22, 33))
                .build();
    }

    /**
     * 那套测试专用：生成携带 ToolExecutionRequest 的 ChatResponse，驱动 dispatch 路径上的分发逻辑。
     */
    private ChatResponse completeResponseWithToolCalls(List<ToolExecutionRequest> requests) {
        return ChatResponse.builder()
                .aiMessage(AiMessage.from(requests))
                .finishReason(FinishReason.STOP)
                .tokenUsage(new TokenUsage(11, 22, 33))
                .build();
    }

    /**
     * 抽象出测试场景，便于直接驱动 LangChain4j handler 回调。
     */
    @FunctionalInterface
    private interface StreamingScenario {
        void accept(ChatRequest request, StreamingChatResponseHandler handler);
    }
}
