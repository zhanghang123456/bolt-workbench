package com.bolt.workbench.backend.modules.chat.infrastructure.persistence.repository;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.modules.chat.domain.repository.ChatRunRepository;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunRecord;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.converter.ChatRunPersistenceConverter;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.entity.AgentChatRunPo;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.mapper.AgentChatRunMapper;
import java.time.OffsetDateTime;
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
            ChatRunRecord recordToPersist = runRecord;
            if (runRecord.getId() == null) {
                recordToPersist = ChatRunRecord.builder()
                        .id(idGenerator.nextId())
                        .conversationId(runRecord.getConversationId())
                        .requestMessageId(runRecord.getRequestMessageId())
                        .assistantMessageId(runRecord.getAssistantMessageId())
                        .provider(runRecord.getProvider())
                        .model(runRecord.getModel())
                        .status(runRecord.getStatus())
                        .mode(runRecord.getMode())
                        .startedAt(runRecord.getStartedAt())
                        .finishedAt(runRecord.getFinishedAt())
                        .finishReason(runRecord.getFinishReason())
                        .errorCode(runRecord.getErrorCode())
                        .errorMessage(runRecord.getErrorMessage())
                        .traceId(runRecord.getTraceId())
                        .requestMetadata(runRecord.getRequestMetadata())
                        .runtimeOptions(runRecord.getRuntimeOptions())
                        .metadata(runRecord.getMetadata())
                        .build();
            }
            AgentChatRunPo po = converter.toPo(recordToPersist);
            chatRunMapper.insert(po);
            return converter.toRecord(po);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to create chat run", ex);
        }
    }

    @Override
    public void markRunning(Long runId, OffsetDateTime startedAt) {
        updateStatus(runId, "RUNNING", null, null, null, startedAt);
    }

    @Override
    public void markCompleted(Long runId, String finishReason, OffsetDateTime finishedAt) {
        updateStatus(runId, "COMPLETED", finishReason, null, null, finishedAt);
    }

    @Override
    public void markFailed(Long runId, String errorCode, String errorMessage, String traceId, OffsetDateTime finishedAt) {
        updateStatus(runId, "FAILED", null, errorCode, errorMessage, finishedAt, traceId);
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

    private void updateStatus(
            Long runId,
            String status,
            String finishReason,
            String errorCode,
            String errorMessage,
            OffsetDateTime finishedAt) {
        updateStatus(runId, status, finishReason, errorCode, errorMessage, finishedAt, null);
    }

    private void updateStatus(
            Long runId,
            String status,
            String finishReason,
            String errorCode,
            String errorMessage,
            OffsetDateTime finishedAt,
            String traceId) {
        try {
            AgentChatRunPo po = chatRunMapper.selectOneById(runId);
            if (po == null) {
                throw new PersistenceInfrastructureException("Chat run not found: " + runId, null);
            }
            po.setStatus(status);
            if (finishReason != null) {
                po.setFinishReason(finishReason);
            }
            if (errorCode != null) {
                po.setErrorCode(errorCode);
            }
            if (errorMessage != null) {
                po.setErrorMessage(errorMessage);
            }
            if (traceId != null) {
                po.setTraceId(traceId);
            }
            if (finishedAt != null) {
                po.setFinishedAt(finishedAt);
            }
            chatRunMapper.update(po);
        } catch (PersistenceInfrastructureException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to update chat run status", ex);
        }
    }
}

