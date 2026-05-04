package com.bolt.workbench.backend.modules.chat.domain.repository;

import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunRecord;
import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * ChatRun 仓储边界，向应用层暴露业务动作语义。
 */
public interface ChatRunRepository {

    ChatRunRecord create(ChatRunRecord runRecord);

    void markRunning(Long runId, OffsetDateTime startedAt);

    void markCompleted(Long runId, String finishReason, OffsetDateTime finishedAt);

    void markFailed(Long runId, String errorCode, String errorMessage, String traceId, OffsetDateTime finishedAt);

    Optional<ChatRunRecord> findById(Long runId);
}

