package com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.domain.LlmToolCall;
import com.bolt.workbench.backend.modules.llm.domain.LlmTextResult;
import com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.CompleteToolCall;
import dev.langchain4j.model.chat.response.PartialThinking;
import dev.langchain4j.model.chat.response.PartialToolCall;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.FluxSink;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
     * typed SSE v2 主链路直接消费结构化事件流，不再经过 provider raw SSE / 自定义 normalizer。
     */
    public Flux<LlmStreamEvent> executeEvents(
            LlmCallApplicationService.PreparedExecution preparedExecution,
            Consumer<LlmTextResult> completionConsumer) {
        StreamingChatModel streamingChatModel = requireStreamingChatModel(preparedExecution);
        ChatRequest request = messageMapper.toRequest(preparedExecution);
        logRequestSummary(preparedExecution, request);
        Consumer<LlmTextResult> safeCompletion = safeCompletionConsumer(completionConsumer);
        return Flux.create(
                sink -> startEventStreaming(streamingChatModel, request, sink, safeCompletion),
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
        ToolCallTracker toolCallTracker = new ToolCallTracker();
        sink.onCancel(() -> cancelled.set(true));
        sink.onDispose(() -> cancelled.set(true));
        try {
            streamingChatModel.chat(request, new StreamingChatResponseHandler() {
                @Override
                public void onPartialResponse(String partialResponse) {
                    emitToken(sink, partialResponse, cancelled, terminated);
                }

                @Override
                public void onPartialToolCall(PartialToolCall partialToolCall) {
                    toolCallTracker.recordPartial(partialToolCall);
                }

                @Override
                public void onCompleteToolCall(CompleteToolCall completeToolCall) {
                    NativeToolCallEvent event = toolCallTracker.recordComplete(completeToolCall);
                    if (event != null) {
                        toolCallConsumer.accept(event);
                    }
                }

                @Override
                public void onCompleteResponse(ChatResponse completeResponse) {
                    completeSink(sink, completeResponse, completionConsumer, toolCallTracker, toolCallConsumer, cancelled, terminated);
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
            ToolCallTracker toolCallTracker,
            Consumer<NativeToolCallEvent> toolCallConsumer,
            AtomicBoolean cancelled,
            AtomicBoolean terminated) {
        if (cancelled.get() || terminated.get()) {
            return;
        }
        try {
            logCompleteResponseSummary(completeResponse);
            LlmTextResult completion = responseMapper.toDomain(completeResponse);
            toolCallTracker.flushMissing(completion == null ? null : completion.getToolCalls(), toolCallConsumer);
            completionConsumer.accept(completion);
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

    private void startEventStreaming(
            StreamingChatModel streamingChatModel,
            ChatRequest request,
            FluxSink<LlmStreamEvent> sink,
            Consumer<LlmTextResult> completionConsumer) {
        AtomicBoolean cancelled = new AtomicBoolean(false);
        AtomicBoolean terminated = new AtomicBoolean(false);
        ToolCallTracker toolCallTracker = new ToolCallTracker();
        sink.onCancel(() -> cancelled.set(true));
        sink.onDispose(() -> cancelled.set(true));
        try {
            streamingChatModel.chat(request, new StreamingChatResponseHandler() {
                @Override
                public void onPartialResponse(String partialResponse) {
                    emitEvent(sink, LlmStreamEvent.textDelta(partialResponse), cancelled, terminated);
                }

                @Override
                public void onPartialThinking(PartialThinking partialThinking) {
                    if (partialThinking != null && partialThinking.text() != null && !partialThinking.text().isEmpty()) {
                        emitEvent(sink, LlmStreamEvent.reasoningDelta(partialThinking.text()), cancelled, terminated);
                    }
                }

                @Override
                public void onPartialToolCall(PartialToolCall partialToolCall) {
                    for (LlmStreamEvent event : toolCallTracker.toPartialEvents(partialToolCall)) {
                        emitEvent(sink, event, cancelled, terminated);
                    }
                }

                @Override
                public void onCompleteToolCall(CompleteToolCall completeToolCall) {
                    for (LlmStreamEvent event : toolCallTracker.toCompleteEvents(completeToolCall)) {
                        emitEvent(sink, event, cancelled, terminated);
                    }
                }

                @Override
                public void onCompleteResponse(ChatResponse completeResponse) {
                    completeEventSink(sink, completeResponse, completionConsumer, toolCallTracker, cancelled, terminated);
                }

                @Override
                public void onError(Throwable error) {
                    failEventSink(sink, error, cancelled, terminated);
                }
            });
        } catch (Throwable error) {
            failEventSink(sink, error, cancelled, terminated);
        }
    }

    private void completeEventSink(
            FluxSink<LlmStreamEvent> sink,
            ChatResponse completeResponse,
            Consumer<LlmTextResult> completionConsumer,
            ToolCallTracker toolCallTracker,
            AtomicBoolean cancelled,
            AtomicBoolean terminated) {
        if (cancelled.get() || terminated.get()) {
            return;
        }
        try {
            logCompleteResponseSummary(completeResponse);
            LlmTextResult completion = responseMapper.toDomain(completeResponse);
            for (LlmStreamEvent event : toolCallTracker.toMissingCompletionEvents(completion == null ? null : completion.getToolCalls())) {
                emitEvent(sink, event, cancelled, terminated);
            }
            if (completion != null && completion.getUsage() != null) {
                emitEvent(sink, LlmStreamEvent.usage(completion.getUsage()), cancelled, terminated);
            }
            if (completion != null && completion.getFinishReason() != null && !completion.getFinishReason().isBlank()) {
                emitEvent(sink, LlmStreamEvent.finish(completion.getFinishReason()), cancelled, terminated);
            }
            completionConsumer.accept(completion);
        } catch (Throwable error) {
            failEventSink(sink, error, cancelled, terminated);
            return;
        }
        if (!terminated.compareAndSet(false, true)) {
            return;
        }
        sink.complete();
    }

    private void emitEvent(
            FluxSink<LlmStreamEvent> sink,
            LlmStreamEvent event,
            AtomicBoolean cancelled,
            AtomicBoolean terminated) {
        if (cancelled.get() || terminated.get() || event == null || event.getType() == null) {
            return;
        }
        if ((event.getType() == LlmStreamEvent.Type.TEXT_DELTA || event.getType() == LlmStreamEvent.Type.REASONING_DELTA)
                && (event.getDelta() == null || event.getDelta().isEmpty())) {
            return;
        }
        sink.next(event);
    }

    private void failEventSink(
            FluxSink<LlmStreamEvent> sink,
            Throwable error,
            AtomicBoolean cancelled,
            AtomicBoolean terminated) {
        if (cancelled.get() || !terminated.compareAndSet(false, true)) {
            return;
        }
        sink.error(error);
    }

    private static final class ToolCallTracker {
        private final Map<Integer, ToolCallState> statesByIndex = new HashMap<>();
        private final Map<String, ToolCallState> statesById = new HashMap<>();

        private void recordPartial(PartialToolCall partialToolCall) {
            stateFor(partialToolCall);
        }

        private NativeToolCallEvent recordComplete(CompleteToolCall completeToolCall) {
            if (completeToolCall == null || completeToolCall.toolExecutionRequest() == null) {
                return null;
            }
            ToolExecutionRequest request = completeToolCall.toolExecutionRequest();
            ToolCallState state = stateFor(completeToolCall.index(), request.id(), request.name());
            state.completed = true;
            state.argumentsJson = request.arguments();
            return new NativeToolCallEvent(state.toolCallId, state.toolName, state.argumentsJson);
        }

        private List<LlmStreamEvent> toPartialEvents(PartialToolCall partialToolCall) {
            if (partialToolCall == null) {
                return List.of();
            }
            ToolCallState state = stateFor(partialToolCall);
            List<LlmStreamEvent> events = new java.util.ArrayList<>();
            if (!state.started) {
                state.started = true;
                events.add(LlmStreamEvent.toolCallStarted(state.toolCallId, state.index, state.toolName));
            }
            if (partialToolCall.partialArguments() != null && !partialToolCall.partialArguments().isEmpty()) {
                events.add(LlmStreamEvent.toolCallArgumentsDelta(
                        state.toolCallId,
                        state.index,
                        state.toolName,
                        partialToolCall.partialArguments()));
            }
            return events;
        }

        private List<LlmStreamEvent> toCompleteEvents(CompleteToolCall completeToolCall) {
            if (completeToolCall == null || completeToolCall.toolExecutionRequest() == null) {
                return List.of();
            }
            ToolExecutionRequest request = completeToolCall.toolExecutionRequest();
            ToolCallState state = stateFor(completeToolCall.index(), request.id(), request.name());
            List<LlmStreamEvent> events = new java.util.ArrayList<>();
            if (!state.started) {
                state.started = true;
                events.add(LlmStreamEvent.toolCallStarted(state.toolCallId, state.index, state.toolName));
            }
            state.completed = true;
            state.argumentsJson = request.arguments();
            events.add(LlmStreamEvent.toolCallCompleted(
                    state.toolCallId,
                    state.index,
                    state.toolName,
                    state.argumentsJson));
            return events;
        }

        private void flushMissing(List<LlmToolCall> toolCalls, Consumer<NativeToolCallEvent> toolCallConsumer) {
            if (toolCalls == null || toolCalls.isEmpty()) {
                return;
            }
            for (LlmToolCall toolCall : toolCalls) {
                ToolCallState state = stateFor(
                        toolCall == null ? null : toolCall.getToolCallIndex(),
                        toolCall == null ? null : toolCall.getToolCallId(),
                        toolCall == null ? null : toolCall.getToolName());
                if (state.completed) {
                    continue;
                }
                state.completed = true;
                state.argumentsJson = toolCall == null ? null : toolCall.getArgumentsJson();
                toolCallConsumer.accept(new NativeToolCallEvent(state.toolCallId, state.toolName, state.argumentsJson));
            }
        }

        private List<LlmStreamEvent> toMissingCompletionEvents(List<LlmToolCall> toolCalls) {
            if (toolCalls == null || toolCalls.isEmpty()) {
                return List.of();
            }
            List<LlmStreamEvent> events = new java.util.ArrayList<>();
            for (LlmToolCall toolCall : toolCalls) {
                ToolCallState state = stateFor(
                        toolCall == null ? null : toolCall.getToolCallIndex(),
                        toolCall == null ? null : toolCall.getToolCallId(),
                        toolCall == null ? null : toolCall.getToolName());
                if (!state.started) {
                    state.started = true;
                    events.add(LlmStreamEvent.toolCallStarted(state.toolCallId, state.index, state.toolName));
                }
                if (state.completed) {
                    continue;
                }
                state.completed = true;
                state.argumentsJson = toolCall == null ? null : toolCall.getArgumentsJson();
                events.add(LlmStreamEvent.toolCallCompleted(
                        state.toolCallId,
                        state.index,
                        state.toolName,
                        state.argumentsJson));
            }
            return events;
        }

        private ToolCallState stateFor(PartialToolCall partialToolCall) {
            return stateFor(
                    partialToolCall == null ? null : partialToolCall.index(),
                    partialToolCall == null ? null : partialToolCall.id(),
                    partialToolCall == null ? null : partialToolCall.name());
        }

        private ToolCallState stateFor(Integer index, String toolCallId, String toolName) {
            String resolvedId = resolveToolCallId(toolCallId, index);
            ToolCallState byId = resolvedId == null ? null : statesById.get(resolvedId);
            if (byId != null) {
                byId.toolName = firstNonBlank(toolName, byId.toolName);
                return byId;
            }
            Integer safeIndex = index == null ? statesByIndex.size() : index;
            ToolCallState existingByIndex = statesByIndex.get(safeIndex);
            if (existingByIndex != null) {
                existingByIndex.toolCallId = firstNonBlank(resolvedId, existingByIndex.toolCallId);
                existingByIndex.toolName = firstNonBlank(toolName, existingByIndex.toolName);
                statesById.put(existingByIndex.toolCallId, existingByIndex);
                return existingByIndex;
            }
            ToolCallState created = new ToolCallState(safeIndex, resolvedId, toolName);
            statesByIndex.put(safeIndex, created);
            statesById.put(created.toolCallId, created);
            return created;
        }

        private String resolveToolCallId(String toolCallId, Integer index) {
            if (toolCallId != null && !toolCallId.isBlank()) {
                return toolCallId;
            }
            return "tool-call-" + (index == null ? statesByIndex.size() + 1 : index + 1);
        }

        private String firstNonBlank(String first, String second) {
            return first != null && !first.isBlank() ? first : second;
        }
    }

    private static final class ToolCallState {
        private final Integer index;
        private String toolCallId;
        private String toolName;
        private String argumentsJson;
        private boolean started;
        private boolean completed;

        private ToolCallState(Integer index, String toolCallId, String toolName) {
            this.index = index;
            this.toolCallId = toolCallId;
            this.toolName = toolName;
        }
    }
}
