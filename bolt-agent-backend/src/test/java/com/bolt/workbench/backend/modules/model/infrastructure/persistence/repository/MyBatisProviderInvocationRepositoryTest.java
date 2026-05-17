package com.bolt.workbench.backend.modules.model.infrastructure.persistence.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.json.JsonColumnMapper;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.invocation.ProviderInvocation;
import com.bolt.workbench.backend.modules.model.domain.invocation.ProviderInvocationId;
import com.bolt.workbench.backend.modules.model.domain.invocation.ProviderInvocationStatus;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.converter.ProviderInvocationPersistenceConverter;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.entity.AgentProviderInvocationPo;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.mapper.AgentProviderInvocationMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

class MyBatisProviderInvocationRepositoryTest {

    private final AgentProviderInvocationMapper mapper = Mockito.mock(AgentProviderInvocationMapper.class);
    private final ProviderInvocationPersistenceConverter converter =
            new ProviderInvocationPersistenceConverter(new JsonColumnMapper(new ObjectMapper()));
    private final IdGenerator idGenerator = () -> 7001L;
    private final DbTimeProvider dbTimeProvider = () -> OffsetDateTime.parse("2026-05-16T11:00:00Z");
    private final MyBatisProviderInvocationRepository repository =
            new MyBatisProviderInvocationRepository(mapper, converter, idGenerator, dbTimeProvider);

    @Test
    void shouldSaveAndQueryProviderInvocationAsDomainObject() {
        ProviderInvocation invocation = ProviderInvocation.builder()
                .traceId("trace-1")
                .runId("run-1")
                .conversationId("conversation-1")
                .useCase(ProviderRuntimeUseCase.LLM_CALL)
                .provider("OpenAI")
                .model("gpt-4o")
                .status(ProviderInvocationStatus.COMPLETED)
                .startedAt(OffsetDateTime.parse("2026-05-16T10:00:00Z"))
                .finishedAt(OffsetDateTime.parse("2026-05-16T10:00:01Z"))
                .latencyMs(1000L)
                .totalTokens(3)
                .metadata(Map.of("id", "resp-1"))
                .build();

        ProviderInvocation saved = repository.save(invocation);

        ArgumentCaptor<AgentProviderInvocationPo> poCaptor = ArgumentCaptor.forClass(AgentProviderInvocationPo.class);
        verify(mapper).insert(poCaptor.capture());
        assertThat(saved.getId()).isEqualTo(ProviderInvocationId.of(7001L));
        assertThat(poCaptor.getValue().getMetadataJson()).contains("resp-1");

        when(mapper.selectOneById(7001L)).thenReturn(poCaptor.getValue());
        assertThat(repository.findById(ProviderInvocationId.of(7001L))).hasValueSatisfying(loaded -> {
            assertThat(loaded.getUseCase()).isEqualTo(ProviderRuntimeUseCase.LLM_CALL);
            assertThat(loaded.getMetadata()).containsEntry("id", "resp-1");
        });

        when(mapper.selectListByQuery(any())).thenReturn(List.of(poCaptor.getValue()));
        assertThat(repository.findByTraceId("trace-1")).singleElement()
                .extracting(ProviderInvocation::getStatus)
                .isEqualTo(ProviderInvocationStatus.COMPLETED);
    }
}
