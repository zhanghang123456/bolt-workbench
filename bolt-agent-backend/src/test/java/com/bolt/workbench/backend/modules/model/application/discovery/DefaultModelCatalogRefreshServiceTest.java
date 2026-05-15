package com.bolt.workbench.backend.modules.model.application.discovery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityCatalogRecord;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityRepository;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilitySource;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelLifecycleStatus;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class DefaultModelCatalogRefreshServiceTest {

    private final ModelCapabilityRepository repository = org.mockito.Mockito.mock(ModelCapabilityRepository.class);
    private final DefaultModelCatalogRefreshService service = new DefaultModelCatalogRefreshService(repository);

    /**
     * 动态发现成功后将模型 upsert 到 agent_model_catalog 对应仓储入口。
     */
    @Test
    void shouldUpsertRuntimeProbeCatalogForDiscoveredModels() {
        service.refreshDiscoveredModels("OpenAI", List.of(new ModelInfo("gpt-dynamic", "GPT Dynamic", "OpenAI", 128000, 16384)));

        ArgumentCaptor<ModelCapabilityCatalogRecord> captor = ArgumentCaptor.forClass(ModelCapabilityCatalogRecord.class);
        verify(repository).saveCatalog(captor.capture());
        assertEquals("OpenAI", captor.getValue().provider());
        assertEquals("gpt-dynamic", captor.getValue().model());
        assertEquals(ModelCapabilitySource.RUNTIME_PROBE, captor.getValue().getProfile().getCapabilitySource());
        assertEquals(ModelLifecycleStatus.AVAILABLE, captor.getValue().getProfile().getLifecycleStatus());
    }

    /**
     * 空发现结果不写 catalog，避免失败或无结果时删除/污染历史目录。
     */
    @Test
    void shouldNotTouchCatalogWhenNoModelsDiscovered() {
        service.refreshDiscoveredModels("OpenAI", List.of());

        verify(repository, never()).saveCatalog(any(ModelCapabilityCatalogRecord.class));
    }
}
