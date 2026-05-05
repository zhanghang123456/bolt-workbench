package com.bolt.workbench.backend.modules.chat.infrastructure.persistence.repository;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.modules.chat.domain.repository.ChatRunRepository;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunRecord;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunStatus;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.converter.ChatRunPersistenceConverter;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.entity.AgentChatRunPo;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.mapper.AgentChatRunMapper;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * MyBatis-Flex 的 ChatRun 仓储实现，内部封装 Mapper 细节。
 */
@Repository
@RequiredArgsConstructor
public class MyBatisChatRunRepository implements ChatRunRepository {

    private final AgentChatRunMapper chatRunMapper;
    private final ChatRunPersistenceConverter converter;
    private final IdGenerator idGenerator;

    @Override
    public ChatRunRecord create(ChatRunRecord runRecord) {
        try {
            OffsetDateTime now = runRecord.getCreatedAt() == null ? OffsetDateTime.now() : runRecord.getCreatedAt();
            ChatRunRecord recordToPersist = ChatRunRecord.builder()
                    .id(runRecord.getId() == null ? idGenerator.nextId() : runRecord.getId())
                    .conversationId(runRecord.getConversationId())
                    .requestMessageId(runRecord.getRequestMessageId())
                    .assistantMessageId(runRecord.getAssistantMessageId())
                    .contextSnapshotId(runRecord.getContextSnapshotId())
                    .provider(runRecord.getProvider())
                    .model(runRecord.getModel())
                    .status(runRecord.getStatus() == null ? ChatRunStatus.CREATED.name() : runRecord.getStatus())
                    .mode(runRecord.getMode())
                    .createdAt(now)
                    .startedAt(runRecord.getStartedAt())
                    .contextPreparedAt(runRecord.getContextPreparedAt())
                    .firstTokenAt(runRecord.getFirstTokenAt())
                    .finishedAt(runRecord.getFinishedAt())
                    .finishReason(runRecord.getFinishReason())
                    .errorCode(runRecord.getErrorCode())
                    .errorMessage(runRecord.getErrorMessage())
                    .errorDetail(runRecord.getErrorDetail())
                    .traceId(runRecord.getTraceId())
                    .requestMetadata(runRecord.getRequestMetadata())
                    .runtimeOptions(runRecord.getRuntimeOptions())
                    .extra(runRecord.getExtra())
                    .build();
            AgentChatRunPo po = converter.toPo(recordToPersist);
            chatRunMapper.insert(po);
            return converter.toRecord(po);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to create chat run", ex);
        }
    }

    @Override
    public void markContextPreparing(Long runId, OffsetDateTime startedAt) {
        updateNonTerminal(runId, po -> {
            po.setStatus(ChatRunStatus.CONTEXT_PREPARING.name());
            if (po.getStartedAt() == null) {
                po.setStartedAt(startedAt);
            }
        });
    }

    @Override
    public void markContextPrepared(Long runId, OffsetDateTime contextPreparedAt) {
        updateNonTerminal(runId, po -> {
            po.setStatus(ChatRunStatus.CONTEXT_PREPARED.name());
            po.setContextPreparedAt(contextPreparedAt);
        });
    }

    @Override
    public void markStreaming(Long runId, OffsetDateTime startedAt) {
        updateNonTerminal(runId, po -> {
            po.setStatus(ChatRunStatus.STREAMING.name());
            if (po.getStartedAt() == null) {
                po.setStartedAt(startedAt);
            }
        });
    }

    @Override
    public void markFirstToken(Long runId, OffsetDateTime firstTokenAt) {
        updateNonTerminal(runId, po -> po.setFirstTokenAt(firstTokenAt));
    }

    @Override
    public void markCompleting(Long runId, OffsetDateTime finishedAt) {
        updateNonTerminal(runId, po -> {
            po.setStatus(ChatRunStatus.COMPLETING.name());
            po.setFinishedAt(finishedAt);
        });
    }

    @Override
    public void markCompleted(Long runId, String finishReason, OffsetDateTime finishedAt) {
        updateNonTerminal(runId, po -> {
            po.setStatus(ChatRunStatus.COMPLETED.name());
            po.setFinishReason(finishReason);
            po.setFinishedAt(finishedAt);
        });
    }

    @Override
    public void markFailed(
            Long runId,
            String errorCode,
            String errorMessage,
            String errorDetail,
            String traceId,
            OffsetDateTime finishedAt) {
        updateNonTerminal(runId, po -> {
            po.setStatus(ChatRunStatus.FAILED.name());
            po.setErrorCode(errorCode);
            po.setErrorMessage(errorMessage);
            po.setErrorDetail(errorDetail);
            if (traceId != null) {
                po.setTraceId(traceId);
            }
            po.setFinishedAt(finishedAt);
        });
    }

    @Override
    public void markCancelling(Long runId, OffsetDateTime finishedAt) {
        updateNonTerminal(runId, po -> {
            po.setStatus(ChatRunStatus.CANCELLING.name());
            po.setFinishedAt(finishedAt);
        });
    }

    @Override
    public void markCancelled(Long runId, String errorCode, String errorMessage, String errorDetail, OffsetDateTime finishedAt) {
        updateNonTerminal(runId, po -> {
            po.setStatus(ChatRunStatus.CANCELLED.name());
            po.setErrorCode(errorCode);
            po.setErrorMessage(errorMessage);
            po.setErrorDetail(errorDetail);
            po.setFinishedAt(finishedAt);
        });
    }

    @Override
    public void markTimeout(Long runId, String errorCode, String errorMessage, String errorDetail, OffsetDateTime finishedAt) {
        updateNonTerminal(runId, po -> {
            po.setStatus(ChatRunStatus.TIMEOUT.name());
            po.setErrorCode(errorCode);
            po.setErrorMessage(errorMessage);
            po.setErrorDetail(errorDetail);
            po.setFinishedAt(finishedAt);
        });
    }

    @Override
    public void bindAssistantMessage(Long runId, Long assistantMessageId) {
        updateNonTerminal(runId, po -> po.setAssistantMessageId(assistantMessageId));
    }

    @Override
    public void bindContextSnapshot(Long runId, Long contextSnapshotId) {
        updateNonTerminal(runId, po -> {
            po.setContextSnapshotId(contextSnapshotId);
            ChatRunRecord record = converter.toRecord(po);
            Map<String, Object> extra = new LinkedHashMap<>(record.getExtra() == null ? Map.of() : record.getExtra());
            extra.put("contextSnapshotId", contextSnapshotId);
            po.setExtraJson(converter.toPo(ChatRunRecord.builder().extra(extra).build()).getExtraJson());
        });
    }

    @Override
    public Optional<ChatRunRecord> findById(Long runId) {
        try {
            AgentChatRunPo po = chatRunMapper.selectOneById(runId);
            return Optional.ofNullable(po).map(converter::toRecord);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load chat run", ex);
        }
    }

    private void updateNonTerminal(Long runId, ChatRunMutation mutation) {
        try {
            AgentChatRunPo po = chatRunMapper.selectOneById(runId);
            if (po == null) {
                throw new PersistenceInfrastructureException("Chat run not found: " + runId, null);
            }
            if (isTerminal(po.getStatus())) {
                return;
            }
            mutation.apply(po);
            chatRunMapper.update(po);
        } catch (PersistenceInfrastructureException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to update chat run", ex);
        }
    }

    private boolean isTerminal(String status) {
        if (status == null) {
            return false;
        }
        try {
            return ChatRunStatus.valueOf(status).isTerminal();
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    @FunctionalInterface
    private interface ChatRunMutation {
        void apply(AgentChatRunPo po);
    }
}
