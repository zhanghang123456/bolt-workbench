package com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.domain.LlmTextResult;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.springframework.stereotype.Component;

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
        ChatModel chatModel = requireChatModel(preparedExecution);
        ChatRequest request = messageMapper.toRequest(preparedExecution);
        ChatResponse response = chatModel.chat(request);
        return responseMapper.toDomain(response);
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
