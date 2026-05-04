package com.bolt.workbench.backend.modules.chat.domain.repository;

import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunRecord;
import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * ChatRun 仓储边界，向应用层暴露业务动作语义。
 */
public interface ChatRunRepository {

    ChatRunRecord create(ChatRunRecord runRecord);

    void markContextPreparing(Long runId, OffsetDateTime startedAt);

    void markContextPrepared(Long runId, OffsetDateTime contextPreparedAt);

    void markStreaming(Long runId, OffsetDateTime startedAt);

    void markFirstToken(Long runId, OffsetDateTime firstTokenAt);

    void markCompleting(Long runId, OffsetDateTime finishedAt);

    void markCompleted(Long runId, String finishReason, OffsetDateTime finishedAt);

    void markFailed(Long runId, String errorCode, String errorMessage, String errorDetail, String traceId, OffsetDateTime finishedAt);

    void markCancelling(Long runId, OffsetDateTime finishedAt);

    void markCancelled(Long runId, String errorCode, String errorMessage, String errorDetail, OffsetDateTime finishedAt);

    void markTimeout(Long runId, String errorCode, String errorMessage, String errorDetail, OffsetDateTime finishedAt);

    void bindAssistantMessage(Long runId, Long assistantMessageId);

    void bindContextSnapshot(Long runId, Long contextSnapshotId);

    Optional<ChatRunRecord> findById(Long runId);
}

