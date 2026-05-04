package com.bolt.workbench.backend.modules.chat.infrastructure.persistence.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.json.JsonColumnMapper;
import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversation;
import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversationStatus;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.converter.ChatConversationPersistenceConverter;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.entity.AgentConversationPo;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.mapper.AgentConversationMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MyBatisChatConversationRepositoryTest {

    private final AgentConversationMapper mapper = org.mockito.Mockito.mock(AgentConversationMapper.class);
    private final ChatConversationPersistenceConverter converter =
            new ChatConversationPersistenceConverter(new JsonColumnMapper(new ObjectMapper()));
    private final IdGenerator idGenerator = () -> 7001L;
    private final MyBatisChatConversationRepository repository =
            new MyBatisChatConversationRepository(mapper, converter, idGenerator);

    @Test
    void createThenFindByIdRoundTripsConversation() {
        ChatConversation created = repository.create(ChatConversation.builder()
                .userId("user-1")
                .tenantId("tenant-1")
                .title("New chat")
                .source("api_chat")
                .metadata(Map.of("chatId", "legacy-chat"))
                .build());
        AgentConversationPo persisted = converter.toPo(created);
        when(mapper.selectOneById(7001L)).thenReturn(persisted);

        ChatConversation loaded = repository.findById(7001L).orElseThrow();

        assertEquals(7001L, created.getId());
        assertEquals(ChatConversationStatus.ACTIVE.name(), loaded.getStatus());
        assertEquals("tenant-1", loaded.getTenantId());
        assertEquals("legacy-chat", loaded.getMetadata().get("chatId"));
        verify(mapper).insert(any(AgentConversationPo.class));
    }

    @Test
    void touchOnlyUpdatesUpdatedAt() {
        AgentConversationPo po = activeConversation();
        OffsetDateTime originalCreatedAt = po.getCreatedAt();
        OffsetDateTime touchedAt = originalCreatedAt.plusMinutes(5);
        when(mapper.selectOneById(7001L)).thenReturn(po);

        repository.touch(7001L, touchedAt);

        assertEquals(touchedAt, po.getUpdatedAt());
        assertEquals(originalCreatedAt, po.getCreatedAt());
        assertEquals(ChatConversationStatus.ACTIVE.name(), po.getStatus());
        verify(mapper).update(po);
    }

    @Test
    void archiveMarksArchivedStatusAndTimestamp() {
        AgentConversationPo po = activeConversation();
        OffsetDateTime archivedAt = po.getCreatedAt().plusMinutes(10);
        when(mapper.selectOneById(7001L)).thenReturn(po);

        repository.archive(7001L, archivedAt);

        assertEquals(ChatConversationStatus.ARCHIVED.name(), po.getStatus());
        assertEquals(archivedAt, po.getArchivedAt());
    }

    @Test
    void softDeleteMarksDeletedStatusAndTimestamp() {
        AgentConversationPo po = activeConversation();
        OffsetDateTime deletedAt = po.getCreatedAt().plusMinutes(15);
        when(mapper.selectOneById(7001L)).thenReturn(po);

        repository.softDelete(7001L, deletedAt);

        assertEquals(ChatConversationStatus.DELETED.name(), po.getStatus());
        assertEquals(deletedAt, po.getDeletedAt());
    }

    @Test
    void metadataJsonSupportsEmptyAndRegularObjects() {
        ChatConversation empty = converter.toDomain(AgentConversationPo.builder()
                .id(1L)
                .status(ChatConversationStatus.ACTIVE.name())
                .metadataJson(null)
                .build());
        ChatConversation regular = converter.toDomain(AgentConversationPo.builder()
                .id(2L)
                .status(ChatConversationStatus.ACTIVE.name())
                .metadataJson("{\"mode\":\"build\",\"count\":2}")
                .build());

        assertTrue(empty.getMetadata().isEmpty());
        assertEquals("build", regular.getMetadata().get("mode"));
        assertEquals(2, regular.getMetadata().get("count"));
    }

    private AgentConversationPo activeConversation() {
        OffsetDateTime createdAt = OffsetDateTime.now();
        return AgentConversationPo.builder()
                .id(7001L)
                .userId("user-1")
                .tenantId("tenant-1")
                .title("New chat")
                .status(ChatConversationStatus.ACTIVE.name())
                .source("api_chat")
                .createdAt(createdAt)
                .updatedAt(createdAt)
                .metadataJson("{}")
                .build();
    }
}
