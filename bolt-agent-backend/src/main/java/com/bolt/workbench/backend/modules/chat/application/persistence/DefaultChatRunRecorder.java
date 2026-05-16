package com.bolt.workbench.backend.modules.chat.application.persistence;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.domain.mode.ChatMode;
import com.bolt.workbench.backend.modules.chat.domain.repository.ChatRunRepository;
import com.bolt.workbench.backend.modules.chat.domain.repository.ChatRunUsageRepository;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunRecord;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunStatus;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunUsageRecord;
import com.bolt.workbench.backend.modules.chat.domain.runid.ChatRunId;
import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.scheduler.Schedulers;

/**
 * 以应用层语义协调 ChatRun/Usage 落库，避免主流程直接接触仓储细节。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DefaultChatRunRecorder implements ChatRunRecorder {

    private final ChatRunRepository chatRunRepository;
    private final ChatRunUsageRepository chatRunUsageRepository;
    private final DbTimeProvider dbTimeProvider;

    /**
     * 首 token 前仅做最小 run 初始化与 running 标记，失败直接抛标准业务异常。
     */
    @Override
    public void initializeOrThrow(ChatExecutionCommand command, ChatExecutionState executionState) {
        try {
            OffsetDateTime now = dbTimeProvider.now();
            ChatRunRecord created = chatRunRepository.create(ChatRunRecord.builder()
                    .provider(command == null ? null : command.getProviderName())
                    .model(command == null || command.getModelSelection() == null ? null : command.getModelSelection().getModel())
                    .status(ChatRunStatus.CREATED.name())
                    .mode(resolveMode(command))
                    .createdAt(now)
                    .startedAt(now)
                    .traceId(resolveTraceId(command))
                    .requestMetadata(toRequestMetadata(command))
                    .runtimeOptions(toRuntimeOptions(command))
                    .extra(Map.of())
                    .build());
            chatRunRepository.markStreaming(created.getId(), now);
            executionState.setRunId(ChatRunId.fromLong(created.getId()));
        } catch (Exception ex) {
            throw new BizException(ErrorCodes.INTERNAL_ERROR, "Failed to initialize chat run");
        }
    }

    /**
     * ChatRun mode 是审计维度，落库前再次兜底，防止内部调用绕过请求归一化。
     */
    private String resolveMode(ChatExecutionCommand command) {
        return ChatMode.resolveValue(command == null ? null : command.getChatMode());
    }


    @Override
    public void markContextPreparing(ChatExecutionState executionState) {
        Long runId = resolveRunId(executionState);
        if (runId == null) {
            return;
        }
        chatRunRepository.markContextPreparing(runId, dbTimeProvider.now());
    }

    @Override
    public void markContextPrepared(ChatExecutionState executionState, Long contextSnapshotId) {
        Long runId = resolveRunId(executionState);
        if (runId == null) {
            return;
        }
        OffsetDateTime now = dbTimeProvider.now();
        chatRunRepository.markContextPrepared(runId, now);
        if (contextSnapshotId != null) {
            chatRunRepository.bindContextSnapshot(runId, contextSnapshotId);
        }
    }

    @Override
    public void markStreaming(ChatExecutionState executionState) {
        Long runId = resolveRunId(executionState);
        if (runId == null) {
            return;
        }
        chatRunRepository.markStreaming(runId, dbTimeProvider.now());
    }

    /**
     * 正常完成后异步更新 run completed 并写 usage，任何异常都只打日志不回抛。
     */
    @Override
    public void persistCompletionAsync(ChatExecutionCommand command, ChatExecutionState executionState) {
        runAsyncSafely("complete", executionState, () -> {
            Long runId = resolveRunId(executionState);
            if (runId == null) {
                return;
            }
            OffsetDateTime now = dbTimeProvider.now();
            chatRunRepository.markCompleted(
                    runId,
                    executionState == null || executionState.getFinishReason() == null
                            ? null
                            : executionState.getFinishReason().getValue(),
                    now);
            persistUsage(runId, executionState == null ? null : executionState.getUsage(), now);
        });
    }

    /**
     * 流内失败后异步标记 run failed，并尽量补写 usage 以支持排障与审计。
     */
    @Override
    public void persistFailureAsync(ChatExecutionCommand command, ChatExecutionState executionState, Throwable error) {
        runAsyncSafely("failed", executionState, () -> {
            Long runId = resolveRunId(executionState);
            if (runId == null) {
                return;
            }
            OffsetDateTime now = dbTimeProvider.now();
            chatRunRepository.markFailed(
                    runId,
                    ErrorCodes.INTERNAL_ERROR,
                    error == null ? "An unexpected error occurred" : error.getMessage(),
                    error == null ? null : error.getClass().getName(),
                    resolveTraceId(command),
                    now);
            persistUsage(runId, executionState == null ? null : executionState.getUsage(), now);
        });
    }

    /**
     * usage 允许缺失，统一降级为 0 并只在收敛点写一次，避免逐 token 入库。
     */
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

    private int safeToken(Integer token) {
        return token == null ? 0 : token;
    }

    private Long resolveRunId(ChatExecutionState executionState) {
        return executionState == null || executionState.getRunId() == null ? null : executionState.getRunId().asLong();
    }

    private String resolveTraceId(ChatExecutionCommand command) {
        RequestContext context = command == null ? null : command.getRequestContext();
        return context == null ? null : context.getTraceId();
    }

    private Map<String, Object> toRequestMetadata(ChatExecutionCommand command) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        RequestContext context = command == null ? null : command.getRequestContext();
        if (context != null) {
            putIfPresent(metadata, "requestId", context.getRequestId());
            putIfPresent(metadata, "workspaceId", context.getWorkspaceId());
            putIfPresent(metadata, "conversationId", context.getConversationId());
            putIfPresent(metadata, "clientVersion", context.getClientVersion());
        }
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

    private void runAsyncSafely(String stage, ChatExecutionState executionState, Runnable runnable) {
        Schedulers.boundedElastic().schedule(() -> {
            try {
                runnable.run();
            } catch (Exception ex) {
                log.warn(
                        "Failed to persist chat run in {} stage, runId={}",
                        stage,
                        executionState == null || executionState.getRunId() == null ? null : executionState.getRunId().getValue(),
                        ex);
            }
        });
    }
}
