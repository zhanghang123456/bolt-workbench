package com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j;

import com.bolt.workbench.backend.modules.llm.domain.LlmTextResult;
import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.ChatResponseMetadata;
import dev.langchain4j.model.output.TokenUsage;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 将 LangChain4j 响应压平为领域结果，保证上层只消费稳定字段。
 */
@Component
public class LangChain4jResponseMapper {

    /**
     * text 是主字段，其他补充信息允许缺失但不能阻塞主文本返回。
     */
    public LlmTextResult toDomain(ChatResponse response) {
        if (response == null) {
            return LlmTextResult.builder().build();
        }
        ChatResponseMetadata responseMetadata = response.metadata();
        return LlmTextResult.builder()
                .text(response.aiMessage() == null ? null : response.aiMessage().text())
                .finishReason(readFinishReason(response, responseMetadata))
                .usage(toUsage(readTokenUsage(response, responseMetadata)))
                .providerMetadata(toProviderMetadata(response))
                .build();
    }

    private LlmUsage toUsage(TokenUsage tokenUsage) {
        if (tokenUsage == null) {
            return null;
        }
        return new LlmUsage(
                tokenUsage.inputTokenCount(),
                tokenUsage.outputTokenCount(),
                tokenUsage.totalTokenCount());
    }

    private Map<String, Object> toProviderMetadata(ChatResponse response) {
        LinkedHashMap<String, Object> metadata = new LinkedHashMap<>();
        ChatResponseMetadata responseMetadata = response.metadata();
        putIfPresent(metadata, "id", response.id());
        putIfPresent(metadata, "modelName", response.modelName());
        if (responseMetadata != null) {
            putIfPresent(metadata, "id", responseMetadata.id());
            putIfPresent(metadata, "modelName", responseMetadata.modelName());
            putIfPresent(metadata, "metadataId", responseMetadata.id());
            putIfPresent(metadata, "metadataModelName", responseMetadata.modelName());
        }
        return metadata.isEmpty() ? null : metadata;
    }

    private String readFinishReason(ChatResponse response, ChatResponseMetadata responseMetadata) {
        if (response.finishReason() != null) {
            return response.finishReason().name();
        }
        return responseMetadata == null || responseMetadata.finishReason() == null
                ? null
                : responseMetadata.finishReason().name();
    }

    private TokenUsage readTokenUsage(ChatResponse response, ChatResponseMetadata responseMetadata) {
        if (response.tokenUsage() != null) {
            return response.tokenUsage();
        }
        return responseMetadata == null ? null : responseMetadata.tokenUsage();
    }

    private void putIfPresent(Map<String, Object> metadata, String key, Object value) {
        if (value != null) {
            metadata.put(key, value);
        }
    }
}
