package com.bolt.workbench.backend.modules.chat.application.conversation;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversation;
import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversationRepository;
import com.bolt.workbench.backend.modules.chat.domain.mode.ChatMode;
import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversationStatus;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 默认 conversation 解析策略：旧前端未传 conversationId 时自动创建。
 */
@Component
@RequiredArgsConstructor
public class DefaultChatConversationResolver implements ChatConversationResolver {

    private static final String DEFAULT_TITLE = "New chat";
    private static final String DEFAULT_SOURCE = "api_chat";

    private final ChatConversationRepository conversationRepository;
    private final DbTimeProvider dbTimeProvider;

    @Override
    public ChatConversation resolve(ChatExecutionCommand command) {
        Long conversationId = parseConversationId(command == null || command.getRequestContext() == null
                ? null
                : command.getRequestContext().getConversationId());
        if (conversationId != null) {
            return conversationRepository.findById(conversationId)
                    .orElseGet(() -> createConversation(command, conversationId));
        }
        return createConversation(command, null);
    }

    private ChatConversation createConversation(ChatExecutionCommand command, Long preferredId) {
        OffsetDateTime now = dbTimeProvider.now();
        RequestContext context = command == null ? null : command.getRequestContext();
        return conversationRepository.create(ChatConversation.builder()
                .id(preferredId)
                .userId(resolveUserId(context))
                .tenantId(context == null ? null : context.getWorkspaceId())
                .title(DEFAULT_TITLE)
                .status(ChatConversationStatus.ACTIVE.name())
                .source(DEFAULT_SOURCE)
                .createdAt(now)
                .updatedAt(now)
                .metadata(toMetadata(command))
                .build());
    }

    private Long parseConversationId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private String resolveUserId(RequestContext context) {
        if (context == null || context.getHeaders() == null) {
            return "anonymous";
        }
        return firstPresent(context.getHeaders(), "x-user-id", "x-bolt-user-id", "user-id");
    }

    private String firstPresent(Map<String, String> headers, String... keys) {
        for (String key : keys) {
            String value = headers.get(key);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "anonymous";
    }

    private Map<String, Object> toMetadata(ChatExecutionCommand command) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        RequestContext context = command == null ? null : command.getRequestContext();
        if (context != null) {
            putIfPresent(metadata, "traceId", context.getTraceId());
            putIfPresent(metadata, "requestId", context.getRequestId());
            putIfPresent(metadata, "clientVersion", context.getClientVersion());
        }
        if (command != null) {
            putIfPresent(metadata, "provider", command.getProviderName());
            putIfPresent(metadata, "mode", ChatMode.resolveValue(command.getChatMode()));
        }
        return metadata;
    }

    private void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }
}
