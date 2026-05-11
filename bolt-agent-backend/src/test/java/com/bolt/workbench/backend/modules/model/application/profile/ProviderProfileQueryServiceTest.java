package com.bolt.workbench.backend.modules.model.application.profile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.modules.model.application.ProviderApplicationService;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderConfigScope;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderEndpoint;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfile;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfileId;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfileRepository;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ProviderProfileQueryServiceTest {

    private final ProviderApplicationService providerApplicationService =
            org.mockito.Mockito.mock(ProviderApplicationService.class);
    private final ProviderProfileRepository providerProfileRepository =
            org.mockito.Mockito.mock(ProviderProfileRepository.class);
    private final ProviderProfileQueryService queryService = new ProviderProfileQueryService(
            providerApplicationService,
            providerProfileRepository);

    /**
     * 验证 workspace 查询会先返回当前 scope 候选，再追加 system fallback。
     */
    @Test
    void shouldReturnWorkspaceCandidatesThenSystemFallback() {
        ModelProvider provider = org.mockito.Mockito.mock(ModelProvider.class);
        when(provider.name()).thenReturn("OpenAI");
        when(providerApplicationService.requireProvider("OpenAI")).thenReturn(provider);
        when(providerProfileRepository.findActiveByScopeAndProvider(ProviderConfigScope.WORKSPACE, "ws-001", "OpenAI"))
                .thenReturn(List.of(profile("workspace-ws-001-openai-default", ProviderConfigScope.WORKSPACE, "ws-001")));
        when(providerProfileRepository.findActiveByScopeAndProvider(ProviderConfigScope.SYSTEM, null, "OpenAI"))
                .thenReturn(List.of(profile("system-openai-default", ProviderConfigScope.SYSTEM, null)));

        List<ProviderProfile> candidates = queryService.listCandidates(
                ProviderConfigScope.WORKSPACE,
                "ws-001",
                "OpenAI");

        assertEquals(2, candidates.size());
        assertEquals(ProviderConfigScope.WORKSPACE, candidates.get(0).getScope());
        assertEquals(ProviderConfigScope.SYSTEM, candidates.get(1).getScope());
    }

    /**
     * 验证 provider alias 会先经 registry 解析为契约名称，再传给仓储层执行查询。
     */
    @Test
    void shouldNormalizeProviderAliasBeforeRepositoryLookup() {
        ModelProvider provider = org.mockito.Mockito.mock(ModelProvider.class);
        when(provider.name()).thenReturn("OpenAI");
        when(providerApplicationService.requireProvider("openai")).thenReturn(provider);
        when(providerProfileRepository.findActiveByScopeAndProvider(ProviderConfigScope.SYSTEM, null, "OpenAI"))
                .thenReturn(List.of(profile("system-openai-default", ProviderConfigScope.SYSTEM, null)));

        queryService.listCandidates(ProviderConfigScope.SYSTEM, null, "openai");

        ArgumentCaptor<String> providerCaptor = ArgumentCaptor.forClass(String.class);
        verify(providerProfileRepository).findActiveByScopeAndProvider(
                org.mockito.Mockito.eq(ProviderConfigScope.SYSTEM),
                org.mockito.Mockito.isNull(),
                providerCaptor.capture());
        assertEquals("OpenAI", providerCaptor.getValue());
    }

    /**
     * 构造最小 profile 样例，保持测试聚焦在查询顺序与 provider 规范化行为。
     */
    private ProviderProfile profile(String profileId, ProviderConfigScope scope, String scopeTargetId) {
        return ProviderProfile.builder()
                .profileId(ProviderProfileId.of(profileId))
                .profileName("default")
                .provider("OpenAI")
                .defaultModel("gpt-4o")
                .scope(scope)
                .scopeTargetId(scopeTargetId)
                .enabled(true)
                .endpoint(ProviderEndpoint.builder()
                        .baseUrl("https://api.openai.com/v1")
                        .openAiCompatible(true)
                        .localRuntime(false)
                        .build())
                .build();
    }
}
