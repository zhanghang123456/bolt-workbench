package com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.domain.LlmTextResult;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.function.Consumer;

/**
 * 封装 LangChain4j 同步调用入口，避免应用层感知 request/response 细节。
 */
@Component
public class LangChain4jLlmExecutor {

    private final LangChain4jMessageMapper messageMapper;
    private final LangChain4jResponseMapper responseMapper;

    public LangChain4jLlmExecutor(
            LangChain4jMessageMapper messageMapper,
            LangChain4jResponseMapper responseMapper) {
        this.messageMapper = messageMapper;
        this.responseMapper = responseMapper;
    }

    /**
     * 直接消费已准备好的同步 bridge，避免重复 provider/credential 解析。
     */
    public LlmTextResult execute(LlmCallApplicationService.PreparedExecution preparedExecution) {
        return execute(preparedExecution, null);
    }

    /**
     * Native tool-call path can reuse the synchronous OpenAI-compatible API and dispatch returned tool calls.
     * This is used as a compatibility fallback for providers whose streaming adapter emits pseudo tool text.
     */
    public LlmTextResult execute(
            LlmCallApplicationService.PreparedExecution preparedExecution,
            Consumer<NativeToolCallEvent> toolCallConsumer) {
        ChatModel chatModel = requireChatModel(preparedExecution);
        ChatRequest request = messageMapper.toRequest(preparedExecution);
        ChatResponse response = chatModel.chat(request);
        dispatchToolCalls(response, safeToolCallConsumer(toolCallConsumer));
        return responseMapper.toDomain(response);
    }

    private void dispatchToolCalls(ChatResponse response, Consumer<NativeToolCallEvent> toolCallConsumer) {
        if (response == null || response.aiMessage() == null) {
            return;
        }
        List<ToolExecutionRequest> requests = response.aiMessage().toolExecutionRequests();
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

    private Consumer<NativeToolCallEvent> safeToolCallConsumer(Consumer<NativeToolCallEvent> toolCallConsumer) {
        return toolCallConsumer == null ? ignored -> {
        } : toolCallConsumer;
    }

    private ChatModel requireChatModel(LlmCallApplicationService.PreparedExecution preparedExecution) {
        if (preparedExecution == null
                || preparedExecution.getBridge() == null
                || preparedExecution.getBridge().getChatModel() == null) {
            throw new BizException(ErrorCodes.INVALID_REQUEST, "Synchronous chat model is required");
        }
        return preparedExecution.getBridge().getChatModel();
    }
}
