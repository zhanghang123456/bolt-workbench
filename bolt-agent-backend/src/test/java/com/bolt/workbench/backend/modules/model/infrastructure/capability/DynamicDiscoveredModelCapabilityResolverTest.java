package com.bolt.workbench.backend.modules.model.infrastructure.capability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.modules.model.domain.capability.CapabilityConfidence;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityCatalogRecord;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityRepository;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilitySource;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelLifecycleStatus;
import java.util.List;
import org.junit.jupiter.api.Test;

class DynamicDiscoveredModelCapabilityResolverTest {

    private final ModelCapabilityRepository repository = org.mockito.Mockito.mock(ModelCapabilityRepository.class);
    private final DynamicDiscoveredModelCapabilityResolver resolver = new DynamicDiscoveredModelCapabilityResolver(repository);

    /**
     * 动态能力 resolver 只读取 ModelCatalog 中的 RUNTIME_PROBE 记录。
     */
    @Test
    void shouldReadRuntimeProbeCatalogOnly() {
        when(repository.findActiveCatalogsByProvider("OpenAI")).thenReturn(List.of(
                catalog("gpt-dynamic", ModelCapabilitySource.RUNTIME_PROBE, 128000),
                catalog("gpt-static", ModelCapabilitySource.STATIC_CATALOG, 64000)));

        List<ModelCapabilityProfile> profiles = resolver.listByProvider("OpenAI");

        assertEquals(1, profiles.size());
        assertEquals("gpt-dynamic", profiles.getFirst().getModel());
        assertEquals(128000, profiles.getFirst().getContextWindow());
        assertEquals(ModelCapabilitySource.RUNTIME_PROBE, profiles.getFirst().getCapabilitySource());
    }

    private ModelCapabilityCatalogRecord catalog(String model, ModelCapabilitySource source, Integer contextWindow) {
        return ModelCapabilityCatalogRecord.builder()
                .profile(ModelCapabilityProfile.builder()
                        .provider("OpenAI")
                        .model(model)
                        .contextWindow(contextWindow)
                        .lifecycleStatus(ModelLifecycleStatus.AVAILABLE)
                        .capabilityConfidence(CapabilityConfidence.DECLARED)
                        .capabilitySource(source)
                        .build())
                .build();
    }
}
