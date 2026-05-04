package com.bolt.workbench.backend.modules.chat.infrastructure.persistence.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.json.JsonColumnMapper;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunUsageRecord;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.converter.ChatRunPersistenceConverter;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.entity.AgentChatRunUsagePo;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.mapper.AgentChatRunUsageMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MyBatisChatRunUsageRepositoryTest {

    private final AgentChatRunUsageMapper mapper = org.mockito.Mockito.mock(AgentChatRunUsageMapper.class);
    private final ChatRunPersistenceConverter converter = new ChatRunPersistenceConverter(new JsonColumnMapper(new ObjectMapper()));
    private final IdGenerator idGenerator = () -> 9001L;
    private final MyBatisChatRunUsageRepository repository = new MyBatisChatRunUsageRepository(mapper, converter, idGenerator);

    @Test
    void upsertByRunIdInsertsWhenMissing() {
        when(mapper.selectOneByRunId(1001L)).thenReturn(null);

        ChatRunUsageRecord saved = repository.upsertByRunId(usage(1001L, 10, 20, 30));

        assertEquals(9001L, saved.getId());
        assertEquals(1001L, saved.getRunId());
        verify(mapper).insert(any(AgentChatRunUsagePo.class));
    }

    @Test
    void upsertByRunIdUpdatesExistingSingleSummary() {
        AgentChatRunUsagePo existing = AgentChatRunUsagePo.builder()
                .id(1L)
                .runId(1001L)
                .inputTokens(1)
                .outputTokens(2)
                .totalTokens(3)
                .createdAt(OffsetDateTime.now().minusSeconds(10))
                .build();
        when(mapper.selectOneByRunId(1001L)).thenReturn(existing);

        ChatRunUsageRecord saved = repository.upsertByRunId(usage(1001L, 10, 20, 30));

        assertEquals(1L, saved.getId());
        assertEquals(10, saved.getInputTokens());
        assertEquals(20, saved.getOutputTokens());
        assertEquals(30, saved.getTotalTokens());
        verify(mapper).update(existing);
        verify(mapper, never()).insert(any(AgentChatRunUsagePo.class));
    }

    private ChatRunUsageRecord usage(Long runId, int input, int output, int total) {
        return ChatRunUsageRecord.builder()
                .runId(runId)
                .inputTokens(input)
                .outputTokens(output)
                .totalTokens(total)
                .reasoningTokens(0)
                .cachedTokens(0)
                .rawUsage(Map.of("source", "test"))
                .createdAt(OffsetDateTime.now())
                .build();
    }
}
