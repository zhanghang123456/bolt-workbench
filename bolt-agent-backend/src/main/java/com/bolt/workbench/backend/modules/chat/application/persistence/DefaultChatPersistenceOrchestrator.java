package com.bolt.workbench.backend.modules.chat.application.persistence;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.chat.application.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.conversation.ChatConversationResolver;
import com.bolt.workbench.backend.modules.chat.application.message.ChatMessageRecorder;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversation;
import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversationRepository;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessageRecord;
import com.bolt.workbench.backend.modules.chat.domain.repository.ChatRunRepository;
import com.bolt.workbench.backend.modules.chat.domain.repository.ChatRunUsageRepository;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunRecord;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunStatus;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunUsageRecord;
import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
import com.bolt.workbench.backend.modules.workspace.domain.Workspace;
import com.bolt.workbench.backend.modules.workspace.domain.WorkspaceRepository;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
    private final ChatRunUsageRepository chatRunUsageRepository;
    private final ChatConversationRepository conversationRepository;
    private final WorkspaceRepository workspaceRepository;
    private final DbTimeProvider dbTimeProvider;

    @Override
    @Transactional
    public ChatPersistenceSession begin(ChatExecutionCommand command) {
        ChatConversation conversation = conversationResolver.resolve(command);
        ensureWorkspaceBound(conversation);
        ChatMessageRecord userMessage = messageRecorder.recordUserMessage(command, conversation);
        ChatRunRecord run = createRun(command, conversation, userMessage);
        return ChatPersistenceSession.builder()
                .conversation(conversation)
                .currentRevision(resolveCurrentRevision(conversation))
                .userMessage(userMessage)
                .run(run)
                .build();
    }


    @Override
    @Transactional
    public ChatPersistenceSession complete(
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            String assistantContent) {
        Long runId = executionState == null || executionState.getRunId() == null
                ? null
                : executionState.getRunId().asLong();
        if (runId == null) {
            return ChatPersistenceSession.builder().build();
        }
        ChatRunRecord run = chatRunRepository.findById(runId)
                .orElseThrow(() -> new BizException(ErrorCodes.INTERNAL_ERROR, "Chat run not found"));
        if (isTerminal(run)) {
            return sessionForRun(run, null);
        }
        Long conversationId = run.getConversationId();
        OffsetDateTime now = dbTimeProvider.now();
        ChatMessageRecord assistantMessage = messageRecorder.recordAssistantMessage(
                command,
                conversationId,
                runId,
                assistantContent,
                assistantMetadata(executionState, Map.of()));
        chatRunRepository.bindAssistantMessage(runId, assistantMessage.getId());
        persistUsage(runId, executionState == null ? null : executionState.getUsage(), now);
        chatRunRepository.markCompleted(
                runId,
                executionState == null || executionState.getFinishReason() == null
                        ? null
                        : executionState.getFinishReason().getValue(),
                now);
        if (conversationId != null) {
            conversationRepository.touch(conversationId, now);
        }
        run.setAssistantMessageId(assistantMessage.getId());
        run.setStatus(ChatRunStatus.COMPLETED.name());
        run.setFinishedAt(now);
        return ChatPersistenceSession.builder()
                .conversation(resolveConversation(conversationId))
                .currentRevision(resolveCurrentRevision(conversationId))
                .run(run)
                .assistantMessage(assistantMessage)
                .build();
    }


    @Override
    @Transactional
    public ChatPersistenceSession fail(
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            Throwable error,
            String assistantContent) {
        return finishAbnormally(
                command,
                executionState,
                assistantContent,
                ChatRunStatus.FAILED,
                resolveErrorCode(error),
                resolveErrorMessage(error),
                error == null ? null : error.getClass().getName(),
                error);
    }

    @Override
    @Transactional
    public ChatPersistenceSession cancel(
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            String assistantContent) {
        return finishAbnormally(
                command,
                executionState,
                assistantContent,
                ChatRunStatus.CANCELLED,
                ErrorCodes.INVALID_REQUEST,
                "Chat run cancelled",
                "cancelled",
                null);
    }

    @Override
    @Transactional
    public ChatPersistenceSession timeout(
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            Throwable error,
            String assistantContent) {
        return finishAbnormally(
                command,
                executionState,
                assistantContent,
                ChatRunStatus.TIMEOUT,
                ErrorCodes.INTERNAL_ERROR,
                "Request timed out",
                error == null ? "timeout" : error.getClass().getName(),
                error);
    }

    private ChatPersistenceSession finishAbnormally(
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            String assistantContent,
            ChatRunStatus terminalStatus,
            String errorCode,
            String errorMessage,
            String errorDetail,
            Throwable error) {
        Long runId = executionState == null || executionState.getRunId() == null
                ? null
                : executionState.getRunId().asLong();
        if (runId == null) {
            return ChatPersistenceSession.builder().build();
        }
        ChatRunRecord run = chatRunRepository.findById(runId)
                .orElseThrow(() -> new BizException(ErrorCodes.INTERNAL_ERROR, "Chat run not found"));
        if (isTerminal(run)) {
            return sessionForRun(run, null);
        }
        Long conversationId = run.getConversationId();
        OffsetDateTime now = dbTimeProvider.now();
        ChatMessageRecord assistantMessage = persistPartialAssistantMessage(
                command, conversationId, runId, assistantContent, terminalStatus, executionState);
        if (assistantMessage != null) {
            chatRunRepository.bindAssistantMessage(runId, assistantMessage.getId());
            run.setAssistantMessageId(assistantMessage.getId());
        }
        if (terminalStatus == ChatRunStatus.CANCELLED) {
            chatRunRepository.markCancelling(runId, now);
            chatRunRepository.markCancelled(runId, errorCode, errorMessage, errorDetail, now);
        } else if (terminalStatus == ChatRunStatus.TIMEOUT) {
            chatRunRepository.markTimeout(runId, errorCode, errorMessage, errorDetail, now);
        } else {
            chatRunRepository.markFailed(runId, errorCode, errorMessage, errorDetail, resolveTraceId(command), now);
        }
        if (conversationId != null) {
            conversationRepository.touch(conversationId, now);
        }
        run.setStatus(terminalStatus.name());
        run.setErrorCode(errorCode);
        run.setErrorMessage(errorMessage);
        run.setErrorDetail(errorDetail);
        run.setFinishedAt(now);
        return ChatPersistenceSession.builder()
                .conversation(resolveConversation(conversationId))
                .currentRevision(resolveCurrentRevision(conversationId))
                .run(run)
                .assistantMessage(assistantMessage)
                .build();
    }

    private ChatMessageRecord persistPartialAssistantMessage(
            ChatExecutionCommand command,
            Long conversationId,
            Long runId,
            String assistantContent,
            ChatRunStatus reason,
            ChatExecutionState executionState) {
        if (assistantContent == null || assistantContent.isBlank() || conversationId == null) {
            return null;
        }
        return messageRecorder.recordAssistantMessage(
                command,
                conversationId,
                runId,
                assistantContent,
                assistantMetadata(executionState, Map.of("partial", true, "reason", reason.name())));
    }

    private boolean isTerminal(ChatRunRecord run) {
        if (run == null || run.getStatus() == null) {
            return false;
        }
        try {
            return ChatRunStatus.valueOf(run.getStatus()).isTerminal();
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    private String resolveErrorCode(Throwable error) {
        if (error instanceof BizException bizException && bizException.getCode() != null) {
            return bizException.getCode();
        }
        return ErrorCodes.INTERNAL_ERROR;
    }

    private String resolveErrorMessage(Throwable error) {
        if (error == null || error.getMessage() == null || error.getMessage().isBlank()) {
            return "An unexpected error occurred";
        }
        return error.getMessage();
    }

    private void persistUsage(Long runId, LlmUsage usage, OffsetDateTime now) {
        chatRunUsageRepository.upsertByRunId(ChatRunUsageRecord.builder()
                .runId(runId)
                .inputTokens(safeToken(usage == null ? null : usage.getInputTokens()))
                .outputTokens(safeToken(usage == null ? null : usage.getOutputTokens()))
                .totalTokens(safeToken(usage == null ? null : usage.getTotalTokens()))
                .reasoningTokens(0)
                .cachedTokens(0)
                .rawUsage(Map.of())
                .createdAt(now)
                .build());
    }

    private ChatPersistenceSession sessionForRun(ChatRunRecord run, ChatMessageRecord assistantMessage) {
        Long conversationId = run == null ? null : run.getConversationId();
        return ChatPersistenceSession.builder()
                .conversation(resolveConversation(conversationId))
                .currentRevision(resolveCurrentRevision(conversationId))
                .run(run)
                .assistantMessage(assistantMessage)
                .build();
    }

    private ChatConversation resolveConversation(Long conversationId) {
        if (conversationId == null) {
            return null;
        }
        return conversationRepository.findById(conversationId).orElse(null);
    }

    private Long resolveCurrentRevision(Long conversationId) {
        return resolveCurrentRevision(resolveConversation(conversationId));
    }

    private Long resolveCurrentRevision(ChatConversation conversation) {
        if (conversation == null || conversation.getWorkspaceId() == null) {
            return null;
        }
        return workspaceRepository.findById(conversation.getWorkspaceId())
                .map(workspace -> workspace.getCurrentRevisionNo() == null ? 0L : workspace.getCurrentRevisionNo())
                .orElse(null);
    }

    private int safeToken(Integer token) {
        return token == null ? 0 : token;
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
                .createdAt(now)
                .startedAt(now)
                .traceId(resolveTraceId(command))
                .requestMetadata(toRequestMetadata(command, conversation, userMessage))
                .runtimeOptions(toRuntimeOptions(command))
                .extra(Map.of())
                .build());
    }

    /**
     * assistant message metadata 只保存 native tool 安全摘要，不写入 file content、arguments 或 credential。
     */
    private Map<String, Object> assistantMetadata(ChatExecutionState executionState, Map<String, Object> baseMetadata) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        if (baseMetadata != null) {
            metadata.putAll(baseMetadata);
        }
        if (executionState == null || !executionState.isNativeToolModeEnabled()) {
            return metadata;
        }
        putIfPresent(metadata, "nativeToolMode", true);
        putIfPresent(metadata, "toolCallCount", executionState.getNativeToolCallCount());
        putIfPresent(metadata, "acceptedActionCount", executionState.getNativeAcceptedActionCount());
        putIfPresent(metadata, "rejectedActionCount", executionState.getNativeRejectedActionCount());
        putIfPresent(metadata, "filePaths", safeList(executionState.getNativeFilePaths()));
        putIfPresent(metadata, "contentHashes", safeList(executionState.getNativeContentHashes()));
        putIfPresent(metadata, "validationCodes", safeList(executionState.getNativeValidationCodes()));
        putIfPresent(metadata, "toolSchemaHash", executionState.getNativeToolSchemaHash());
        putIfPresent(metadata, "nativeFailureCode", executionState.getNativeFailureCode());
        return metadata;
    }

    /**
     * 复制 list 避免调用方后续修改，同时过滤空摘要字段。
     */
    private List<String> safeList(List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        return values.stream()
                .filter(value -> value != null && !value.isBlank())
                .distinct()
                .toList();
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
            putIfPresent(metadata, "requestWorkspaceId", context.getWorkspaceId());
            putIfPresent(metadata, "conversationId", context.getConversationId());
            putIfPresent(metadata, "clientVersion", context.getClientVersion());
        }
        putIfPresent(metadata, "resolvedConversationId", conversation == null ? null : conversation.getId());
        putIfPresent(metadata, "workspaceId", conversation == null ? null : conversation.getWorkspaceId());
        putIfPresent(metadata, "userMessageId", userMessage == null ? null : userMessage.getId());
        return metadata;
    }

    private Map<String, Object> toRuntimeOptions(ChatExecutionCommand command) {
        Map<String, Object> options = new LinkedHashMap<>();
        if (command != null) {
            putIfPresent(options, "maxLlmSteps", command.getMaxLlmSteps());
            putIfPresent(options, "enableToolCalls", command.getEnableToolCalls());
        }
        return options;
    }

    private void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }

    private void ensureWorkspaceBound(ChatConversation conversation) {
        if (conversation == null || conversation.getId() == null) {
            return;
        }
        if (conversation.getWorkspaceId() != null) {
            return;
        }
        OffsetDateTime now = dbTimeProvider.now();
        Workspace workspace = workspaceRepository.findByConversationId(conversation.getId())
                .orElseGet(() -> workspaceRepository.create(Workspace.builder()
                        .conversationId(conversation.getId())
                        .currentRevisionNo(0L)
                        .createdAt(now)
                        .updatedAt(now)
                        .metadata(Map.of())
                        .build()));
        conversationRepository.bindWorkspace(conversation.getId(), workspace.getId(), now);
        conversation.setWorkspaceId(workspace.getId());
        conversation.setUpdatedAt(now);
    }
}
