package com.bolt.workbench.backend.modules.chat.infrastructure.persistence.repository;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessageRecord;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessageRepository;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessageSequencePolicy;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.converter.ChatMessagePersistenceConverter;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.entity.AgentMessagePo;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.mapper.AgentMessageMapper;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * MyBatis-Flex Message 仓储实现，封装 Mapper 与 PO 细节。
 */
@Repository
@RequiredArgsConstructor
public class MyBatisChatMessageRepository implements ChatMessageRepository {

    private final AgentMessageMapper messageMapper;
    private final ChatMessagePersistenceConverter converter;
    private final IdGenerator idGenerator;
    private final ChatMessageSequencePolicy sequencePolicy = new ChatMessageSequencePolicy();

    @Override
    public ChatMessageRecord save(ChatMessageRecord messageRecord) {
        try {
            ChatMessageRecord recordToPersist = normalizeForInsert(messageRecord);
            AgentMessagePo po = converter.toPo(recordToPersist);
            messageMapper.insert(po);
            return converter.toDomain(po);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to save chat message", ex);
        }
    }

    @Override
    public ChatMessageRecord appendWithNextSequence(ChatMessageRecord messageRecord) {
        long next = nextSequenceNo(messageRecord.getConversationId());
        messageRecord.setSequenceNo(next);
        return save(messageRecord);
    }

    @Override
    public Optional<ChatMessageRecord> findById(Long messageId) {
        try {
            AgentMessagePo po = messageMapper.selectOneById(messageId);
            return Optional.ofNullable(po).map(converter::toDomain);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load chat message", ex);
        }
    }

    @Override
    public List<ChatMessageRecord> findRecentByConversationId(Long conversationId, int limit) {
        try {
            List<AgentMessagePo> rows = messageMapper.selectRecentByConversationId(conversationId, Math.max(0, limit));
            List<ChatMessageRecord> records = new ArrayList<>(rows.stream().map(converter::toDomain).toList());
            Collections.reverse(records);
            return records;
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load recent chat messages", ex);
        }
    }

    @Override
    public List<ChatMessageRecord> findByConversationId(Long conversationId) {
        try {
            return messageMapper.selectByConversationId(conversationId).stream()
                    .map(converter::toDomain)
                    .toList();
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load chat messages", ex);
        }
    }

    @Override
    public long nextSequenceNo(Long conversationId) {
        Long max = messageMapper.selectMaxSequenceNo(conversationId);
        return sequencePolicy.next(max == null ? 0L : max);
    }

    private ChatMessageRecord normalizeForInsert(ChatMessageRecord messageRecord) {
        OffsetDateTime now = messageRecord.getCreatedAt() == null ? OffsetDateTime.now() : messageRecord.getCreatedAt();
        return ChatMessageRecord.builder()
                .id(messageRecord.getId() == null ? idGenerator.nextId() : messageRecord.getId())
                .conversationId(messageRecord.getConversationId())
                .role(messageRecord.getRole())
                .contentText(messageRecord.getContentText())
                .contentJson(messageRecord.getContentJson() == null || messageRecord.getContentJson().isEmpty()
                        ? converter.defaultTextContent(messageRecord.getContentText())
                        : messageRecord.getContentJson())
                .provider(messageRecord.getProvider())
                .model(messageRecord.getModel())
                .runId(messageRecord.getRunId())
                .sequenceNo(messageRecord.getSequenceNo() == null ? nextSequenceNo(messageRecord.getConversationId()) : messageRecord.getSequenceNo())
                .createdAt(now)
                .metadata(messageRecord.getMetadata())
                .build();
    }
}
