package com.bolt.workbench.backend.modules.chat.infrastructure.persistence.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.json.JsonColumnMapper;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunRecord;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunStatus;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.converter.ChatRunPersistenceConverter;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.entity.AgentChatRunPo;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.mapper.AgentChatRunMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;

class MyBatisChatRunRepositoryTest {

    private final AgentChatRunMapper mapper = org.mockito.Mockito.mock(AgentChatRunMapper.class);
    private final ChatRunPersistenceConverter converter = new ChatRunPersistenceConverter(new JsonColumnMapper(new ObjectMapper()));
    private final IdGenerator idGenerator = () -> 1001L;
    private final MyBatisChatRunRepository repository = new MyBatisChatRunRepository(mapper, converter, idGenerator);

    @Test
    void createDefaultsStatusToCreated() {
        ChatRunRecord created = repository.create(ChatRunRecord.builder()
                .conversationId(1L)
                .requestMessageId(2L)
                .provider("openai")
                .model("gpt")
                .mode("build")
                .build());

        assertEquals(1001L, created.getId());
        assertEquals(ChatRunStatus.CREATED.name(), created.getStatus());
        assertTrue(created.getCreatedAt() != null);
        verify(mapper).insert(any(AgentChatRunPo.class));
    }

    @Test
    void normalStatusFlowCanComplete() {
        AgentChatRunPo po = runPo(ChatRunStatus.CREATED.name());
        when(mapper.selectOneById(1001L)).thenReturn(po);
        OffsetDateTime now = OffsetDateTime.now();

        repository.markContextPreparing(1001L, now);
        repository.markContextPrepared(1001L, now.plusSeconds(1));
        repository.markStreaming(1001L, now.plusSeconds(2));
        repository.markFirstToken(1001L, now.plusSeconds(3));
        repository.markCompleting(1001L, now.plusSeconds(4));
        repository.markCompleted(1001L, "stop", now.plusSeconds(5));

        assertEquals(ChatRunStatus.COMPLETED.name(), po.getStatus());
        assertEquals("stop", po.getFinishReason());
        assertEquals(now.plusSeconds(1), po.getContextPreparedAt());
        assertEquals(now.plusSeconds(3), po.getFirstTokenAt());
    }

    @Test
    void completedRunCannotBeOverwrittenByFailed() {
        AgentChatRunPo po = runPo(ChatRunStatus.COMPLETED.name());
        when(mapper.selectOneById(1001L)).thenReturn(po);

        repository.markFailed(1001L, "ERR", "failed", "detail", "trace", OffsetDateTime.now());

        assertEquals(ChatRunStatus.COMPLETED.name(), po.getStatus());
        verify(mapper, never()).update(any(AgentChatRunPo.class));
    }

    @Test
    void failedRunCannotBeOverwrittenByCompleted() {
        AgentChatRunPo po = runPo(ChatRunStatus.FAILED.name());
        when(mapper.selectOneById(1001L)).thenReturn(po);

        repository.markCompleted(1001L, "stop", OffsetDateTime.now());

        assertEquals(ChatRunStatus.FAILED.name(), po.getStatus());
        verify(mapper, never()).update(any(AgentChatRunPo.class));
    }

    @Test
    void cancelledRunCannotBeOverwrittenByCompleted() {
        AgentChatRunPo po = runPo(ChatRunStatus.CANCELLED.name());
        when(mapper.selectOneById(1001L)).thenReturn(po);

        repository.markCompleted(1001L, "stop", OffsetDateTime.now());

        assertEquals(ChatRunStatus.CANCELLED.name(), po.getStatus());
        verify(mapper, never()).update(any(AgentChatRunPo.class));
    }

    @Test
    void timeoutRunCannotBeOverwrittenByCompleted() {
        AgentChatRunPo po = runPo(ChatRunStatus.TIMEOUT.name());
        when(mapper.selectOneById(1001L)).thenReturn(po);

        repository.markCompleted(1001L, "stop", OffsetDateTime.now());

        assertEquals(ChatRunStatus.TIMEOUT.name(), po.getStatus());
        verify(mapper, never()).update(any(AgentChatRunPo.class));
    }

    @Test
    void bindAssistantMessageBeforeTerminalState() {
        AgentChatRunPo po = runPo(ChatRunStatus.STREAMING.name());
        when(mapper.selectOneById(1001L)).thenReturn(po);

        repository.bindAssistantMessage(1001L, 2002L);

        assertEquals(2002L, po.getAssistantMessageId());
        verify(mapper).update(po);
    }

    @Test
    void bindContextSnapshotStoresDedicatedColumnAndExtraJson() {
        AgentChatRunPo po = runPo(ChatRunStatus.STREAMING.name());
        when(mapper.selectOneById(1001L)).thenReturn(po);

        repository.bindContextSnapshot(1001L, 3003L);

        assertEquals(3003L, po.getContextSnapshotId());
        assertTrue(po.getExtraJson().contains("contextSnapshotId"));
        assertTrue(po.getExtraJson().contains("3003"));
    }

    private AgentChatRunPo runPo(String status) {
        return AgentChatRunPo.builder()
                .id(1001L)
                .conversationId(1L)
                .requestMessageId(2L)
                .provider("openai")
                .model("gpt")
                .mode("build")
                .status(status)
                .build();
    }
}
