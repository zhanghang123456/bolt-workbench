package com.bolt.workbench.backend.modules.model.application.capability;

import com.bolt.workbench.backend.modules.model.application.ProviderApplicationService;
import com.bolt.workbench.backend.modules.model.application.credential.ProviderCredentialResolutionService;
import com.bolt.workbench.backend.modules.model.contract.parser.ProviderSettingCookieParser;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelProviderRegistry;
import com.bolt.workbench.backend.modules.model.domain.ProviderCapabilities;
import com.bolt.workbench.backend.modules.model.domain.ProviderInfo;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilityConfidence;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilitySource;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelLifecycleStatus;
import com.bolt.workbench.backend.modules.model.infrastructure.capability.CompositeModelCapabilityResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderRuntimeConfig;
import com.bolt.workbench.backend.modules.model.infrastructure.provider.StaticProviderRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DefaultModelCapabilityApplicationServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 验证 capability 查询会先通过 provider registry 做兼容名解析，再走统一 resolver。
     */
    @Test
    void shouldResolveCapabilityForLegacyProviderAliases() {
        DefaultModelCapabilityApplicationService service = new DefaultModelCapabilityApplicationService(
                providerApplicationService(List.of(fakeProvider("xAI"), fakeProvider("Z.ai"), fakeProvider("OpenAILike"), fakeProvider("LMStudio"))),
                echoingCompositeResolver());

        ModelCapabilityProfile xaiProfile = service.getCapability("xai", "grok-2");
        ModelCapabilityProfile zaiProfile = service.getCapability("zai", "glm-4.6");

        assertEquals("xAI", xaiProfile.getProvider());
        assertEquals("xAI", captureResolvedProvider(service, "xai", "grok-2"));
        assertEquals("Z.ai", zaiProfile.getProvider());
        assertEquals("Z.ai", captureResolvedProvider(service, "zai", "glm-4.6"));
    }

    /**
     * 验证 listCapabilities 对 legacy provider 名称同样可用，不会因 alias 归一化而失败。
     */
    @Test
    void shouldListCapabilitiesForLegacyProviderAliases() {
        CompositeModelCapabilityResolver resolver = Mockito.mock(CompositeModelCapabilityResolver.class);
        Mockito.when(resolver.listByProvider("OpenAILike")).thenReturn(List.of(profile("OpenAILike", "foo-model")));
        Mockito.when(resolver.listByProvider("LMStudio")).thenReturn(List.of(profile("LMStudio", "local-model")));

        DefaultModelCapabilityApplicationService service = new DefaultModelCapabilityApplicationService(
                providerApplicationService(List.of(fakeProvider("OpenAILike"), fakeProvider("LMStudio"))),
                resolver);

        List<ModelCapabilityProfile> openAiLikeProfiles = service.listCapabilities("openai-like");
        List<ModelCapabilityProfile> lmStudioProfiles = service.listCapabilities("lm-studio");

        assertEquals("OpenAILike", openAiLikeProfiles.getFirst().getProvider());
        assertEquals("LMStudio", lmStudioProfiles.getFirst().getProvider());
    }

    /**
     * 通过 Mockito 捕获 resolver 实际收到的 provider 名，验证 registry 归一化结果。
     */
    private String captureResolvedProvider(DefaultModelCapabilityApplicationService service, String provider, String model) {
        CompositeModelCapabilityResolver resolver = Mockito.mock(CompositeModelCapabilityResolver.class);
        Mockito.when(resolver.resolve(Mockito.anyString(), Mockito.anyString()))
                .thenReturn(Optional.of(profile("xAI", model)));
        DefaultModelCapabilityApplicationService proxyService = new DefaultModelCapabilityApplicationService(
                providerApplicationService(List.of(fakeProvider("xAI"), fakeProvider("Z.ai"))),
                resolver);

        proxyService.getCapability(provider, model);

        ArgumentCaptor<String> providerCaptor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(resolver).resolve(providerCaptor.capture(), Mockito.eq(model));
        return providerCaptor.getValue();
    }

    /**
     * 构造最小 ProviderApplicationService，复用真实 registry alias 解析行为。
     */
    private ProviderApplicationService providerApplicationService(List<ModelProvider> providers) {
        ProviderCredentialResolutionService credentialResolutionService = Mockito.mock(ProviderCredentialResolutionService.class);
        ModelProviderRegistry registry = new StaticProviderRegistry(providers);
        return new ProviderApplicationService(registry, credentialResolutionService, new ProviderSettingCookieParser(objectMapper));
    }

    /**
     * 以 mock resolver 输出固定画像，便于只聚焦 application service 的 provider 归一化行为。
     */
    private CompositeModelCapabilityResolver echoingCompositeResolver() {
        CompositeModelCapabilityResolver resolver = Mockito.mock(CompositeModelCapabilityResolver.class);
        Mockito.when(resolver.resolve(Mockito.anyString(), Mockito.anyString()))
                .thenAnswer(invocation -> Optional.of(profile(invocation.getArgument(0), invocation.getArgument(1))));
        Mockito.when(resolver.listByProvider(Mockito.anyString()))
                .thenAnswer(invocation -> List.of(profile(invocation.getArgument(0), "echo-model")));
        return resolver;
    }

    /**
     * 构造仅暴露 provider 名称的假 provider，满足 registry 与 application service 的最小依赖。
     */
    private ModelProvider fakeProvider(String name) {
        return new ModelProvider() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public List<ModelInfo> staticModels() {
                return List.of();
            }

            @Override
            public ProviderInfo providerInfo() {
                return new ProviderInfo(name, List.of(), null, null, null);
            }

            @Override
            public ProviderRuntimeConfig runtimeConfig() {
                return ProviderRuntimeConfig.builder().build();
            }

            @Override
            public ProviderCapabilities capabilities() {
                return new ProviderCapabilities();
            }
        };
    }

    /**
     * 构造断言用基础画像，保持测试关注点集中在 provider alias 与调用路径。
     */
    private ModelCapabilityProfile profile(String provider, String model) {
        return ModelCapabilityProfile.builder()
                .provider(provider)
                .model(model)
                .streaming(CapabilitySupport.SUPPORTED)
                .lifecycleStatus(ModelLifecycleStatus.AVAILABLE)
                .capabilityConfidence(CapabilityConfidence.DECLARED)
                .capabilitySource(ModelCapabilitySource.PROVIDER_METADATA)
                .build();
    }
}
