package com.bolt.workbench.backend.modules.model.infrastructure.persistence.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.domain.discovery.ProviderModelSnapshot;
import com.bolt.workbench.backend.modules.model.domain.discovery.ProviderModelSnapshotStatus;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.DynamicModelCacheKey;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.converter.ProviderModelSnapshotPersistenceConverter;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.entity.AgentProviderModelCachePo;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.mapper.AgentProviderModelCacheMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class MyBatisProviderModelSnapshotRepositoryTest {

    private final AgentProviderModelCacheMapper mapper = org.mockito.Mockito.mock(AgentProviderModelCacheMapper.class);
    private final ProviderModelSnapshotPersistenceConverter converter =
            new ProviderModelSnapshotPersistenceConverter(new ObjectMapper());
    private final IdGenerator idGenerator = () -> 9901L;
    private final DbTimeProvider dbTimeProvider = () -> OffsetDateTime.parse("2026-05-10T10:00:00Z");
    private final MyBatisProviderModelSnapshotRepository repository =
            new MyBatisProviderModelSnapshotRepository(mapper, converter, idGenerator, dbTimeProvider);

    /**
     * 稳定 credential 来源 discovery 成功后允许写入 PG snapshot。
     */
    @Test
    void shouldPersistSuccessSnapshotForStableCredentialSource() {
        when(mapper.selectOneByQuery(any())).thenReturn(null);

        repository.saveSuccess(cacheKey(), CredentialSource.SERVER_ENV, List.of(model("gpt-4.1")));

        ArgumentCaptor<AgentProviderModelCachePo> captor = ArgumentCaptor.forClass(AgentProviderModelCachePo.class);
        verify(mapper).insert(captor.capture());
        ProviderModelSnapshot snapshot = converter.toSnapshot(captor.getValue());
        assertEquals(9901L, snapshot.getId());
        assertEquals(ProviderModelSnapshotStatus.SUCCESS, snapshot.getStatus());
        assertEquals(CredentialSource.SERVER_ENV, snapshot.getCredentialSource());
        assertEquals("gpt-4.1", snapshot.getModels().getFirst().getName());
    }

    /**
     * 临时 request/header/cookie 来源默认不写长期 snapshot，避免模型列表泄露风险。
     */
    @Test
    void shouldSkipLongTermSnapshotForTemporaryCredentialSource() {
        repository.saveSuccess(cacheKey(), CredentialSource.REQUEST_BODY, List.of(model("temporary-model")));

        verify(mapper, never()).insert(any(AgentProviderModelCachePo.class));
        verify(mapper, never()).update(any(AgentProviderModelCachePo.class));
    }

    /**
     * Provider 失败只记录失败 metadata，不清空同一 scope 下最后一次成功模型列表。
     */
    @Test
    void shouldKeepLastSuccessfulModelsWhenSavingFailureSnapshot() {
        AgentProviderModelCachePo successPo = converter.toPo(ProviderModelSnapshot.builder()
                .id(1001L)
                .provider("OpenAI")
                .cacheKey("OpenAI:scope:base:credential")
                .status(ProviderModelSnapshotStatus.SUCCESS)
                .credentialSource(CredentialSource.PROFILE_REFERENCE)
                .models(List.of(model("gpt-success")))
                .createdAt(OffsetDateTime.parse("2026-05-10T09:00:00Z"))
                .updatedAt(OffsetDateTime.parse("2026-05-10T09:00:00Z"))
                .build());
        when(mapper.selectOneByQuery(any())).thenReturn(successPo, successPo);

        repository.saveFailure(cacheKey(), CredentialSource.PROFILE_REFERENCE, "PROVIDER_ERROR", "IllegalStateException");

        ArgumentCaptor<AgentProviderModelCachePo> captor = ArgumentCaptor.forClass(AgentProviderModelCachePo.class);
        verify(mapper).update(captor.capture());
        ProviderModelSnapshot snapshot = converter.toSnapshot(captor.getValue());
        assertEquals(ProviderModelSnapshotStatus.FAILED, snapshot.getStatus());
        assertEquals("PROVIDER_ERROR", snapshot.getFailureCode());
        assertEquals("gpt-success", snapshot.getModels().getFirst().getName());
    }

    /**
     * 兜底读取只要求 snapshot 内有模型列表，因此 failure metadata 行也可保留成功模型作为回退来源。
     */
    @Test
    void shouldLoadSnapshotModelsAfterFailureMetadataWasSaved() {
        when(mapper.selectOneByQuery(any())).thenReturn(converter.toPo(ProviderModelSnapshot.builder()
                .id(1002L)
                .provider("OpenAI")
                .cacheKey("OpenAI:scope:base:credential")
                .status(ProviderModelSnapshotStatus.FAILED)
                .models(List.of(model("gpt-success")))
                .build()));

        assertTrue(repository.findLastSuccessful(cacheKey()).isPresent());
        assertEquals("gpt-success", repository.findLastSuccessful(cacheKey()).orElseThrow().getModels().getFirst().getName());
    }

    private DynamicModelCacheKey cacheKey() {
        return DynamicModelCacheKey.builder()
                .providerName("OpenAI")
                .profileScopeHash("scope")
                .baseUrlHash("base")
                .credentialHash("credential")
                .build();
    }

    private ModelInfo model(String name) {
        return new ModelInfo(name, name, "OpenAI", 128000, 16384);
    }
}
