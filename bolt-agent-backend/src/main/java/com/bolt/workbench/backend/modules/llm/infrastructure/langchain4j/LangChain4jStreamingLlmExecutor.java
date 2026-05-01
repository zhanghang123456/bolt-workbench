package com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.FluxSink;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 将 LangChain4j 的流式回调桥接为 Reactor Flux，避免上层直接处理第三方 handler。
 */
@Component
@RequiredArgsConstructor
public class LangChain4jStreamingLlmExecutor {

    private final LangChain4jMessageMapper messageMapper;

    /**
     * 复用已准备好的 streaming model 与请求映射，统一输出原始 token 流。
     */
    public Flux<String> execute(LlmCallApplicationService.PreparedExecution preparedExecution) {
        StreamingChatModel streamingChatModel = requireStreamingChatModel(preparedExecution);
        ChatRequest request = messageMapper.toRequest(preparedExecution);
        return Flux.create(sink -> startStreaming(streamingChatModel, request, sink), FluxSink.OverflowStrategy.BUFFER);
    }

    /**
     * 将 LangChain4j 回调注册到 sink，并在取消后忽略后续 token 与终止信号。
     */
    private void startStreaming(StreamingChatModel streamingChatModel, ChatRequest request, FluxSink<String> sink) {
        AtomicBoolean cancelled = new AtomicBoolean(false);
        AtomicBoolean terminated = new AtomicBoolean(false);
        sink.onCancel(() -> cancelled.set(true));
        sink.onDispose(() -> cancelled.set(true));
        try {
            streamingChatModel.chat(request, new StreamingChatResponseHandler() {
                @Override
                public void onPartialResponse(String partialResponse) {
                    emitToken(sink, partialResponse, cancelled, terminated);
                }

                @Override
                public void onCompleteResponse(ChatResponse completeResponse) {
                    completeSink(sink, cancelled, terminated);
                }

                @Override
                public void onError(Throwable error) {
                    failSink(sink, error, cancelled, terminated);
                }
            });
        } catch (Throwable error) {
            failSink(sink, error, cancelled, terminated);
        }
    }

    /**
     * 仅透传非空 token，并保证 cancel/complete 后不再继续写出。
     */
    private void emitToken(
            FluxSink<String> sink,
            String token,
            AtomicBoolean cancelled,
            AtomicBoolean terminated) {
        if (cancelled.get() || terminated.get() || token == null || token.isEmpty()) {
            return;
        }
        sink.next(token);
    }

    /**
     * 只允许第一次完成信号生效，保持 completion 行为可预测。
     */
    private void completeSink(FluxSink<String> sink, AtomicBoolean cancelled, AtomicBoolean terminated) {
        if (cancelled.get() || !terminated.compareAndSet(false, true)) {
            return;
        }
        sink.complete();
    }

    /**
     * 只允许第一次错误信号生效，避免终止后重复向下游抛错。
     */
    private void failSink(
            FluxSink<String> sink,
            Throwable error,
            AtomicBoolean cancelled,
            AtomicBoolean terminated) {
        if (cancelled.get() || !terminated.compareAndSet(false, true)) {
            return;
        }
        sink.error(error);
    }

    /**
     * 强制要求 prepareExecution 已准备好流式模型，避免错误落到运行期深处。
     */
    private StreamingChatModel requireStreamingChatModel(LlmCallApplicationService.PreparedExecution preparedExecution) {
        if (preparedExecution == null
                || preparedExecution.getBridge() == null
                || preparedExecution.getBridge().getStreamingChatModel() == null) {
            throw new BizException(ErrorCodes.INVALID_REQUEST, "Streaming chat model is required");
        }
        return preparedExecution.getBridge().getStreamingChatModel();
    }
}
