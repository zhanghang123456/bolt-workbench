package com.bolt.workbench.backend.modules.chat.application.message;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversation;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessagePart;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessageRecord;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessageRepository;
import com.bolt.workbench.backend.modules.chat.domain.role.ChatMessageRole;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 默认 Message 记录器：只保存本次请求最后一条 user message。
 */
@Component
@RequiredArgsConstructor
public class DefaultChatMessageRecorder implements ChatMessageRecorder {

    private final ChatMessageRepository messageRepository;
    private final DbTimeProvider dbTimeProvider;

    @Override
    public ChatMessageRecord recordUserMessage(ChatExecutionCommand command, ChatConversation conversation) {
        ChatMessage userMessage = findLastUserMessage(command);
        return messageRepository.appendWithNextSequence(ChatMessageRecord.builder()
                .conversationId(conversation.getId())
                .role("user")
                .contentText(toContentText(userMessage))
                .contentJson(toContentJson(userMessage))
                .createdAt(dbTimeProvider.now())
                .metadata(toMetadata(userMessage))
                .build());
    }


    @Override
    public ChatMessageRecord recordAssistantMessage(
            ChatExecutionCommand command,
            Long conversationId,
            Long runId,
            String assistantContent) {
        return recordAssistantMessage(command, conversationId, runId, assistantContent, Map.of());
    }

    @Override
    public ChatMessageRecord recordAssistantMessage(
            ChatExecutionCommand command,
            Long conversationId,
            Long runId,
            String assistantContent,
            Map<String, Object> metadata) {
        String content = assistantContent == null ? "" : assistantContent;
        return messageRepository.appendWithNextSequence(ChatMessageRecord.builder()
                .conversationId(conversationId)
                .role("assistant")
                .contentText(content)
                .contentJson(List.of(Map.of("type", "text", "text", content)))
                .provider(command == null ? null : command.getProviderName())
                .model(command == null || command.getModelSelection() == null ? null : command.getModelSelection().getModel())
                .runId(runId)
                .createdAt(dbTimeProvider.now())
                .metadata(metadata == null ? Map.of() : metadata)
                .build());
    }

    private ChatMessage findLastUserMessage(ChatExecutionCommand command) {
        List<ChatMessage> messages = command == null ? null : command.getMessages();
        if (messages == null || messages.isEmpty()) {
            throw new BizException(ErrorCodes.INVALID_REQUEST, "User message is required");
        }
        for (int i = messages.size() - 1; i >= 0; i--) {
            ChatMessage message = messages.get(i);
            if (message != null && message.getRole() == ChatMessageRole.USER) {
                return message;
            }
        }
        throw new BizException(ErrorCodes.INVALID_REQUEST, "User message is required");
    }

    private String toContentText(ChatMessage message) {
        if (message == null) {
            return "";
        }
        if (message.getContent() instanceof String text) {
            return text;
        }
        if (message.getParts() != null && !message.getParts().isEmpty()) {
            StringBuilder builder = new StringBuilder();
            for (ChatMessagePart part : message.getParts()) {
                if (part != null && part.getText() != null) {
                    builder.append(part.getText());
                }
            }
            return builder.toString();
        }
        return message.getContent() == null ? "" : message.getContent().toString();
    }

    private List<Map<String, Object>> toContentJson(ChatMessage message) {
        if (message == null || message.getParts() == null || message.getParts().isEmpty()) {
            return List.of(Map.of("type", "text", "text", toContentText(message)));
        }
        return message.getParts().stream().map(this::toPartMap).toList();
    }

    private Map<String, Object> toPartMap(ChatMessagePart part) {
        Map<String, Object> map = new LinkedHashMap<>();
        putIfPresent(map, "type", part.getType());
        putIfPresent(map, "text", part.getText());
        putIfPresent(map, "mimeType", part.getMimeType());
        putIfPresent(map, "data", part.getData());
        putIfPresent(map, "toolInvocation", part.getToolInvocation());
        if (part.getExtra() != null) {
            map.putAll(part.getExtra());
        }
        return map;
    }

    private Map<String, Object> toMetadata(ChatMessage message) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        putIfPresent(metadata, "clientMessageId", message.getId());
        if (message.getAnnotations() != null && !message.getAnnotations().isEmpty()) {
            metadata.put("annotations", message.getAnnotations());
        }
        if (message.getExperimentalAttachments() != null && !message.getExperimentalAttachments().isEmpty()) {
            metadata.put("experimentalAttachments", message.getExperimentalAttachments());
        }
        if (message.getExtra() != null) {
            metadata.putAll(message.getExtra());
        }
        return metadata;
    }

    private void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }
}
