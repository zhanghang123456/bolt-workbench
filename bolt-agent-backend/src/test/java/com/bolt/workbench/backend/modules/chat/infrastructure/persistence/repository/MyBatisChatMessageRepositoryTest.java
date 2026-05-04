package com.bolt.workbench.backend.modules.chat.infrastructure.persistence.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessageRecord;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.converter.ChatMessagePersistenceConverter;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.entity.AgentMessagePo;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.mapper.AgentMessageMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MyBatisChatMessageRepositoryTest {

    private final AgentMessageMapper mapper = org.mockito.Mockito.mock(AgentMessageMapper.class);
    private final ChatMessagePersistenceConverter converter = new ChatMessagePersistenceConverter(new ObjectMapper());
    private final IdGenerator idGenerator = () -> 8001L;
    private final MyBatisChatMessageRepository repository = new MyBatisChatMessageRepository(mapper, converter, idGenerator);

    @Test
    void savesUserMessageWithDefaultTextContentJson() {
        when(mapper.selectMaxSequenceNo(100L)).thenReturn(0L);

        ChatMessageRecord saved = repository.appendWithNextSequence(ChatMessageRecord.builder()
                .conversationId(100L)
                .role("user")
                .contentText("hello")
                .metadata(Map.of())
                .build());

        assertEquals(8001L, saved.getId());
        assertEquals(1L, saved.getSequenceNo());
        assertEquals("hello", saved.getContentJson().get(0).get("text"));
        verify(mapper).insert(any(AgentMessagePo.class));
    }

    @Test
    void savesAssistantMessageWithoutCleaningArtifactsOrActions() {
        when(mapper.selectMaxSequenceNo(100L)).thenReturn(1L);
        String content = "Answer\n<boltArtifact id=\"a\"><boltAction type=\"file\">x</boltAction></boltArtifact>";

        ChatMessageRecord saved = repository.appendWithNextSequence(ChatMessageRecord.builder()
                .conversationId(100L)
                .runId(200L)
                .role("assistant")
                .provider("openai")
                .model("gpt")
                .contentText(content)
                .build());

        assertEquals(2L, saved.getSequenceNo());
        assertEquals(content, saved.getContentText());
        assertTrue(saved.getContentJson().get(0).get("text").toString().contains("<boltArtifact"));
    }

    @Test
    void sequenceNoIncrementsWithinConversation() {
        when(mapper.selectMaxSequenceNo(100L)).thenReturn(41L);

        assertEquals(42L, repository.nextSequenceNo(100L));
    }

    @Test
    void findRecentReturnsAscendingSequenceOrder() {
        when(mapper.selectRecentByConversationId(100L, 2)).thenReturn(List.of(
                po(2L, "assistant", 2L),
                po(1L, "user", 1L)));

        List<ChatMessageRecord> recent = repository.findRecentByConversationId(100L, 2);

        assertEquals(1L, recent.get(0).getSequenceNo());
        assertEquals(2L, recent.get(1).getSequenceNo());
    }

    @Test
    void contentJsonAndPartialMetadataRoundTrip() {
        AgentMessagePo po = po(3L, "assistant", 3L);
        po.setContentJson("[{\"type\":\"text\",\"text\":\"partial\"}]");
        po.setMetadataJson("{\"partial\":true,\"reason\":\"cancelled\"}");
        when(mapper.selectOneById(3L)).thenReturn(po);

        ChatMessageRecord loaded = repository.findById(3L).orElseThrow();

        assertEquals("partial", loaded.getContentJson().get(0).get("text"));
        assertEquals(true, loaded.getMetadata().get("partial"));
    }

    @Test
    void findByConversationIdUsesSequenceOrderingFromMapper() {
        when(mapper.selectByConversationId(100L)).thenReturn(List.of(po(1L, "user", 1L), po(2L, "assistant", 2L)));

        List<ChatMessageRecord> messages = repository.findByConversationId(100L);

        assertEquals(List.of(1L, 2L), messages.stream().map(ChatMessageRecord::getSequenceNo).toList());
    }

    private AgentMessagePo po(Long id, String role, Long sequenceNo) {
        return AgentMessagePo.builder()
                .id(id)
                .conversationId(100L)
                .runId(200L)
                .role(role)
                .contentText("message-" + id)
                .contentJson("[{\"type\":\"text\",\"text\":\"message-" + id + "\"}]")
                .provider("openai")
                .model("gpt")
                .sequenceNo(sequenceNo)
                .createdAt(OffsetDateTime.now())
                .metadataJson("{}")
                .build();
    }
}
