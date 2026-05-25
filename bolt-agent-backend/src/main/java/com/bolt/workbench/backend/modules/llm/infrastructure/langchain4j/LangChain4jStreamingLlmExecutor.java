package com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.domain.LlmTextResult;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.FluxSink;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * 将 LangChain4j 的流式回调桥接为 Reactor Flux，避免上层直接处理第三方 handler。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class LangChain4jStreamingLlmExecutor {

    private final LangChain4jMessageMapper messageMapper;
    private final LangChain4jResponseMapper responseMapper;

    /**
     * 复用已准备好的 streaming model 与请求映射，统一输出原始 token 流。
     */
    public Flux<String> execute(LlmCallApplicationService.PreparedExecution preparedExecution) {
        return execute(preparedExecution, null);
    }

    /**
     * 为上层补充 completion 元数据回调，同时保持 token 流接口不变。
     */
    public Flux<String> execute(
            LlmCallApplicationService.PreparedExecution preparedExecution,
            Consumer<LlmTextResult> completionConsumer) {
        return execute(preparedExecution, completionConsumer, null);
    }

    /**
     * T07 Block 8 / Block B：在保留 token 流接口的前提下，额外把 LLM 在终态响应里返回的原生 tool-call 通过
     * toolCallConsumer 派发出去，供上层组装 NativeToolCallEvent 后续接入工具调度。
     */
    public Flux<String> execute(
            LlmCallApplicationService.PreparedExecution preparedExecution,
            Consumer<LlmTextResult> completionConsumer,
            Consumer<NativeToolCallEvent> toolCallConsumer) {
        StreamingChatModel streamingChatModel = requireStreamingChatModel(preparedExecution);
        ChatRequest request = messageMapper.toRequest(preparedExecution);
        logRequestSummary(preparedExecution, request);
        Consumer<LlmTextResult> safeCompletion = safeCompletionConsumer(completionConsumer);
        Consumer<NativeToolCallEvent> safeToolCalls = safeToolCallConsumer(toolCallConsumer);
        return Flux.create(
                sink -> startStreaming(streamingChatModel, request, sink, safeCompletion, safeToolCalls),
                FluxSink.OverflowStrategy.BUFFER);
    }

    /**
     * 将 LangChain4j 回调注册到 sink，并在取消后忽略后续 token 与终止信号。
     */
    private void startStreaming(
            StreamingChatModel streamingChatModel,
            ChatRequest request,
            FluxSink<String> sink,
            Consumer<LlmTextResult> completionConsumer,
            Consumer<NativeToolCallEvent> toolCallConsumer) {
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
                    completeSink(sink, completeResponse, completionConsumer, toolCallConsumer, cancelled, terminated);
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
    private void completeSink(
            FluxSink<String> sink,
            ChatResponse completeResponse,
            Consumer<LlmTextResult> completionConsumer,
            Consumer<NativeToolCallEvent> toolCallConsumer,
            AtomicBoolean cancelled,
            AtomicBoolean terminated) {
        if (cancelled.get() || terminated.get()) {
            return;
        }
        try {
            logCompleteResponseSummary(completeResponse);
            dispatchToolCalls(completeResponse, toolCallConsumer);
            completionConsumer.accept(responseMapper.toDomain(completeResponse));
        } catch (Throwable error) {
            failSink(sink, error, cancelled, terminated);
            return;
        }
        if (!terminated.compareAndSet(false, true)) {
            return;
        }
        sink.complete();
    }

    /**
     * T07 Block 8 / Block B：将 LLM 终态响应里的原生 tool-call 请求逐条映射为 NativeToolCallEvent。
     * 当响应未携带 aiMessage 或 toolExecutionRequests 为空时静默跳过，避免污染既有 token / completion 行为。
     */
    private void dispatchToolCalls(
            ChatResponse completeResponse,
            Consumer<NativeToolCallEvent> toolCallConsumer) {
        if (completeResponse == null || completeResponse.aiMessage() == null) {
            return;
        }
        List<ToolExecutionRequest> requests = completeResponse.aiMessage().toolExecutionRequests();
        if (requests == null || requests.isEmpty()) {
            return;
        }
        for (ToolExecutionRequest request : requests) {
            if (request == null) {
                continue;
            }
            toolCallConsumer.accept(new NativeToolCallEvent(request.id(), request.name(), request.arguments()));
        }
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


    /**
     * 输出真实交给 LangChain4j provider adapter 的 request 摘要，只记录 provider/model/tool 名称，不记录 prompt 或参数内容。
     */
    private void logRequestSummary(LlmCallApplicationService.PreparedExecution preparedExecution, ChatRequest request) {
        if (!log.isDebugEnabled()) {
            return;
        }
        String provider = preparedExecution == null || preparedExecution.getBridge() == null
                || preparedExecution.getBridge().getModelSelection() == null
                ? null
                : preparedExecution.getBridge().getModelSelection().getProvider();
        String model = preparedExecution == null || preparedExecution.getBridge() == null
                || preparedExecution.getBridge().getModelSelection() == null
                ? null
                : preparedExecution.getBridge().getModelSelection().getModel();
        List<ToolSpecification> toolSpecifications = request == null ? null : request.toolSpecifications();
        log.debug(
                "LLM streaming request prepared: provider={}, model={}, toolCount={}, toolNames={}",
                provider,
                model,
                toolSpecifications == null ? 0 : toolSpecifications.size(),
                toolSpecifications == null ? List.of() : toolSpecifications.stream().map(ToolSpecification::name).toList());
    }

    /**
     * 输出 provider 终态响应里的 native tool-call 数量和名称，不记录 arguments，避免泄露文件内容或凭证。
     */
    private void logCompleteResponseSummary(ChatResponse completeResponse) {
        if (!log.isDebugEnabled()) {
            return;
        }
        List<ToolExecutionRequest> requests = completeResponse == null || completeResponse.aiMessage() == null
                ? null
                : completeResponse.aiMessage().toolExecutionRequests();
        log.debug(
                "LLM streaming complete response observed: toolCallCount={}, toolNames={}",
                requests == null ? 0 : requests.size(),
                requests == null ? List.of() : requests.stream().map(ToolExecutionRequest::name).toList());
    }

    private Consumer<LlmTextResult> safeCompletionConsumer(Consumer<LlmTextResult> completionConsumer) {
        return completionConsumer == null ? ignored -> {
        } : completionConsumer;
    }

    /**
     * T07 Block 8：与 completion consumer 一致的空安全表纪，保证 toolCallConsumer 不为 null。
     */
    private Consumer<NativeToolCallEvent> safeToolCallConsumer(Consumer<NativeToolCallEvent> toolCallConsumer) {
        return toolCallConsumer == null ? ignored -> {
        } : toolCallConsumer;
    }
}
