package com.bolt.workbench.backend.modules.chat.application.persistence;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.conversation.ChatConversationResolver;
import com.bolt.workbench.backend.modules.chat.application.message.ChatMessageRecorder;
import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversation;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessageRecord;
import com.bolt.workbench.backend.modules.chat.domain.repository.ChatRunRepository;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunRecord;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunStatus;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 默认 Chat 持久化编排器：在单一事务内完成 conversation、user message 与 run 的 begin 记录。
 */
@Component
@RequiredArgsConstructor
public class DefaultChatPersistenceOrchestrator implements ChatPersistenceOrchestrator {

    private final ChatConversationResolver conversationResolver;
    private final ChatMessageRecorder messageRecorder;
    private final ChatRunRepository chatRunRepository;
    private final DbTimeProvider dbTimeProvider;

    @Override
    @Transactional
    public ChatPersistenceSession begin(ChatExecutionCommand command) {
        ChatConversation conversation = conversationResolver.resolve(command);
        ChatMessageRecord userMessage = messageRecorder.recordUserMessage(command, conversation);
        ChatRunRecord run = createRun(command, conversation, userMessage);
        return ChatPersistenceSession.builder()
                .conversation(conversation)
                .userMessage(userMessage)
                .run(run)
                .build();
    }

    private ChatRunRecord createRun(
            ChatExecutionCommand command, ChatConversation conversation, ChatMessageRecord userMessage) {
        OffsetDateTime now = dbTimeProvider.now();
        return chatRunRepository.create(ChatRunRecord.builder()
                .conversationId(conversation.getId())
                .requestMessageId(userMessage.getId())
                .provider(command == null ? null : command.getProviderName())
                .model(command == null || command.getModelSelection() == null ? null : command.getModelSelection().getModel())
                .status(ChatRunStatus.CREATED.name())
                .mode(command == null || command.getChatMode() == null ? null : command.getChatMode().getValue())
                .createdAt(now)
                .startedAt(now)
                .traceId(resolveTraceId(command))
                .requestMetadata(toRequestMetadata(command, conversation, userMessage))
                .runtimeOptions(toRuntimeOptions(command))
                .extra(Map.of())
                .build());
    }

    private String resolveTraceId(ChatExecutionCommand command) {
        RequestContext context = command == null ? null : command.getRequestContext();
        return context == null ? null : context.getTraceId();
    }

    private Map<String, Object> toRequestMetadata(
            ChatExecutionCommand command, ChatConversation conversation, ChatMessageRecord userMessage) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        RequestContext context = command == null ? null : command.getRequestContext();
        if (context != null) {
            putIfPresent(metadata, "requestId", context.getRequestId());
            putIfPresent(metadata, "workspaceId", context.getWorkspaceId());
            putIfPresent(metadata, "conversationId", context.getConversationId());
            putIfPresent(metadata, "clientVersion", context.getClientVersion());
        }
        putIfPresent(metadata, "resolvedConversationId", conversation == null ? null : conversation.getId());
        putIfPresent(metadata, "userMessageId", userMessage == null ? null : userMessage.getId());
        return metadata;
    }

    private Map<String, Object> toRuntimeOptions(ChatExecutionCommand command) {
        Map<String, Object> options = new LinkedHashMap<>();
        if (command != null) {
            putIfPresent(options, "maxLlmSteps", command.getMaxLlmSteps());
            putIfPresent(options, "maxResponseSegments", command.getMaxResponseSegments());
            putIfPresent(options, "enableContinuation", command.getEnableContinuation());
            putIfPresent(options, "enableToolCalls", command.getEnableToolCalls());
        }
        return options;
    }

    private void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }
}
