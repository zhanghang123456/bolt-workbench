package com.bolt.workbench.backend.modules.model.infrastructure.persistence.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilityConfidence;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.capability.CodingCapability;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityCatalogRecord;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityOverrideRecord;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilitySource;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelLifecycleStatus;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.converter.ModelCapabilityPersistenceConverter;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.entity.AgentModelCapabilityOverridePo;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.entity.AgentModelCatalogPo;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.mapper.AgentModelCapabilityOverrideMapper;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.mapper.AgentModelCatalogMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class MyBatisModelCapabilityRepositoryTest {

    private final AgentModelCatalogMapper catalogMapper = org.mockito.Mockito.mock(AgentModelCatalogMapper.class);
    private final AgentModelCapabilityOverrideMapper overrideMapper =
            org.mockito.Mockito.mock(AgentModelCapabilityOverrideMapper.class);
    private final ModelCapabilityPersistenceConverter converter =
            new ModelCapabilityPersistenceConverter(new ObjectMapper());
    private final IdGenerator idGenerator = () -> 8801L;
    private final DbTimeProvider dbTimeProvider = () -> OffsetDateTime.parse("2026-05-10T08:00:00Z");
    private final MyBatisModelCapabilityRepository repository = new MyBatisModelCapabilityRepository(
            catalogMapper,
            overrideMapper,
            converter,
            idGenerator,
            dbTimeProvider);

    /**
     * 验证 catalog 可按 provider + model 持久化并查询，保持仓储只返回领域对象。
     */
    @Test
    void shouldSaveAndQueryCatalogByProviderAndModel() {
        when(catalogMapper.selectOneByQuery(any())).thenReturn(null, converter.toCatalogPo(catalogRecord()));

        ModelCapabilityCatalogRecord saved = repository.saveCatalog(catalogRecord());
        Optional<ModelCapabilityCatalogRecord> loaded = repository.findActiveCatalog("OpenAI", "gpt-4.1");

        assertEquals(8801L, saved.getId());
        assertTrue(loaded.isPresent());
        assertEquals(128000, loaded.orElseThrow().getProfile().getContextWindow());
        assertEquals(ModelCapabilitySource.STATIC_CATALOG, loaded.orElseThrow().getProfile().getCapabilitySource());
        verify(catalogMapper).insert(any(AgentModelCatalogPo.class));
    }

    /**
     * 验证 disabled override 会作为活动覆盖记录返回，不与软删除混淆。
     */
    @Test
    void shouldSaveAndQueryDisabledOverride() {
        when(overrideMapper.selectOneByQuery(any())).thenReturn(null, converter.toOverridePo(disabledOverrideRecord()));

        ModelCapabilityOverrideRecord saved = repository.saveOverride(disabledOverrideRecord());
        Optional<ModelCapabilityOverrideRecord> loaded = repository.findActiveOverride("OpenAI", "gpt-4.1-mini");

        assertEquals(8801L, saved.getId());
        assertTrue(loaded.isPresent());
        assertEquals(ModelLifecycleStatus.DISABLED, loaded.orElseThrow().getProfile().getLifecycleStatus());
        assertEquals(ModelCapabilitySource.MANUAL_OVERRIDE, loaded.orElseThrow().getProfile().getCapabilitySource());
        verify(overrideMapper).insert(any(AgentModelCapabilityOverridePo.class));
    }

    /**
     * 验证软删除后的 catalog 与 override 不再出现在活动查询结果中。
     */
    @Test
    void shouldExcludeSoftDeletedCatalogAndOverrideFromActiveQueries() {
        when(catalogMapper.selectOneById(301L)).thenReturn(converter.toCatalogPo(catalogRecord().toBuilder().id(301L).build()));
        when(catalogMapper.selectOneByQuery(any())).thenReturn(null);
        when(overrideMapper.selectOneById(401L)).thenReturn(converter.toOverridePo(disabledOverrideRecord().toBuilder().id(401L).build()));
        when(overrideMapper.selectOneByQuery(any())).thenReturn(null);
        OffsetDateTime deletedAt = OffsetDateTime.parse("2026-05-10T09:00:00Z");

        repository.softDeleteCatalog(301L, deletedAt);
        repository.softDeleteOverride(401L, deletedAt);

        assertTrue(repository.findActiveCatalog("OpenAI", "gpt-4.1").isEmpty());
        assertTrue(repository.findActiveOverride("OpenAI", "gpt-4.1-mini").isEmpty());
        verify(catalogMapper).update(any(AgentModelCatalogPo.class));
        verify(overrideMapper).update(any(AgentModelCapabilityOverridePo.class));
    }

    /**
     * 构造 catalog 样例，覆盖能力字段、来源字段与时间字段回填逻辑。
     */
    private ModelCapabilityCatalogRecord catalogRecord() {
        return ModelCapabilityCatalogRecord.builder()
                .profile(ModelCapabilityProfile.builder()
                        .provider("OpenAI")
                        .model("gpt-4.1")
                        .streaming(CapabilitySupport.SUPPORTED)
                        .toolCalling(CapabilitySupport.SUPPORTED)
                        .structuredOutput(CapabilitySupport.SUPPORTED)
                        .reasoning(CapabilitySupport.SUPPORTED)
                        .contextWindow(128000)
                        .maxOutputTokens(16384)
                        .codingCapability(CodingCapability.builder()
                                .recommended(true)
                                .confidence(CapabilityConfidence.VERIFIED)
                                .rationale("默认编码模型")
                                .build())
                        .lifecycleStatus(ModelLifecycleStatus.AVAILABLE)
                        .capabilityConfidence(CapabilityConfidence.DECLARED)
                        .capabilitySource(ModelCapabilitySource.STATIC_CATALOG)
                        .build())
                .build();
    }

    /**
     * 构造 disabled override 样例，验证禁用与软删除语义不会混淆。
     */
    private ModelCapabilityOverrideRecord disabledOverrideRecord() {
        return ModelCapabilityOverrideRecord.builder()
                .profile(ModelCapabilityProfile.builder()
                        .provider("OpenAI")
                        .model("gpt-4.1-mini")
                        .lifecycleStatus(ModelLifecycleStatus.DISABLED)
                        .capabilitySource(ModelCapabilitySource.MANUAL_OVERRIDE)
                        .build())
                .build();
    }
}
