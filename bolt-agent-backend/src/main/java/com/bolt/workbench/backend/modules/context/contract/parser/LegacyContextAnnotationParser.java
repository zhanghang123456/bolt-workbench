package com.bolt.workbench.backend.modules.context.contract.parser;

import com.bolt.workbench.backend.modules.context.contract.dto.ChatSummaryAnnotationDto;
import com.bolt.workbench.backend.modules.context.contract.dto.CodeContextAnnotationDto;
import com.bolt.workbench.backend.modules.context.domain.ChatContextSummary;
import com.bolt.workbench.backend.modules.context.domain.CodeContextBuffer;
import com.bolt.workbench.backend.modules.context.domain.ContextAnnotationSnapshot;
import com.bolt.workbench.backend.modules.context.domain.ContextMessage;
import com.bolt.workbench.backend.modules.context.domain.ContextMessageRole;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 只从最后一条 assistant message 恢复旧 context annotations，并保持旧扫描停止语义。
 */
@Component
public class LegacyContextAnnotationParser {

    private final ObjectMapper objectMapper;

    public LegacyContextAnnotationParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 遇到第一条 `codeContext` 或 `chatSummary` 后立即停止，精确复刻旧 `extractCurrentContext` 逻辑。
     */
    public ContextAnnotationSnapshot parse(List<ContextMessage> messages) {
        ContextMessage lastAssistantMessage = findLastAssistantMessage(messages);
        if (lastAssistantMessage == null || lastAssistantMessage.getAnnotations() == null || lastAssistantMessage.getAnnotations().isEmpty()) {
            return ContextAnnotationSnapshot.empty();
        }

        ChatContextSummary chatContextSummary = null;
        CodeContextBuffer codeContextBuffer = null;

        for (Object annotation : lastAssistantMessage.getAnnotations()) {
            JsonNode root = objectMapper.valueToTree(annotation);
            JsonNode typeNode = root.get("type");
            if (typeNode == null || !typeNode.isTextual()) {
                continue;
            }

            String type = typeNode.asText();
            if ("codeContext".equals(type)) {
                CodeContextAnnotationDto dto = objectMapper.convertValue(annotation, CodeContextAnnotationDto.class);
                codeContextBuffer = new CodeContextBuffer(dto.getFiles() == null ? List.of() : List.copyOf(dto.getFiles()));
                break;
            }
            if ("chatSummary".equals(type)) {
                ChatSummaryAnnotationDto dto = objectMapper.convertValue(annotation, ChatSummaryAnnotationDto.class);
                chatContextSummary = new ChatContextSummary(dto.getSummary(), dto.getChatId());
                break;
            }
        }

        return new ContextAnnotationSnapshot(chatContextSummary, codeContextBuffer);
    }

    private ContextMessage findLastAssistantMessage(List<ContextMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return null;
        }

        for (int index = messages.size() - 1; index >= 0; index--) {
            ContextMessage message = messages.get(index);
            if (message != null && message.getRole() == ContextMessageRole.ASSISTANT) {
                return message;
            }
        }
        return null;
    }
}
