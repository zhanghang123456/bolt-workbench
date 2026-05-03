package com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j;

import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.LlmTextResult;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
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
     * 统一构造最小 PreparedExecution，保证测试覆盖现有桥接入口。
     */
    private LlmCallApplicationService.PreparedExecution preparedExecution(StreamingScenario scenario) {
        StreamingChatModel streamingChatModel = new StreamingChatModel() {
            @Override
            public void chat(ChatRequest chatRequest, StreamingChatResponseHandler handler) {
                scenario.accept(chatRequest, handler);
            }
        };
        return LlmCallApplicationService.PreparedExecution.builder()
                .prompt(LlmPrompt.singleUserMessage("system", "hello"))
                .options(LlmExecutionOptions.builder().streamOutput(true).build())
                .bridge(LlmCallApplicationService.ResolvedModelBridge.builder()
                        .modelSelection(new ModelSelection("OpenAI", "gpt-4o"))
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
     * 抽象出测试场景，便于直接驱动 LangChain4j handler 回调。
     */
    @FunctionalInterface
    private interface StreamingScenario {
        void accept(ChatRequest request, StreamingChatResponseHandler handler);
    }
}
