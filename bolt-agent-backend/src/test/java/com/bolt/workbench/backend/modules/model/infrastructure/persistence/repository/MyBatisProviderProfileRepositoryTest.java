package com.bolt.workbench.backend.modules.model.infrastructure.persistence.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.json.JsonColumnMapper;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.domain.credential.ProviderCredentialRef;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderConfigScope;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderEndpoint;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfile;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfileId;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.converter.ProviderProfilePersistenceConverter;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.entity.AgentProviderProfileCredentialPo;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.entity.AgentProviderProfilePo;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.mapper.AgentProviderProfileCredentialMapper;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.mapper.AgentProviderProfileMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class MyBatisProviderProfileRepositoryTest {

    private final AgentProviderProfileMapper profileMapper = org.mockito.Mockito.mock(AgentProviderProfileMapper.class);
    private final AgentProviderProfileCredentialMapper credentialMapper =
            org.mockito.Mockito.mock(AgentProviderProfileCredentialMapper.class);
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final ProviderProfilePersistenceConverter converter = new ProviderProfilePersistenceConverter(
            new JsonColumnMapper(objectMapper),
            objectMapper);
    private final AtomicLong nextId = new AtomicLong(9201L);
    private final IdGenerator idGenerator = nextId::getAndIncrement;
    private final DbTimeProvider dbTimeProvider = () -> OffsetDateTime.parse("2026-05-10T09:00:00Z");
    private final MyBatisProviderProfileRepository repository = new MyBatisProviderProfileRepository(
            profileMapper,
            credentialMapper,
            converter,
            idGenerator,
            dbTimeProvider);

    /**
     * 验证 system profile 可带默认 credential ref 持久化并查询，且 provider 会规范为契约名称。
     */
    @Test
    void shouldSaveAndQuerySystemProfileWithDefaultCredentialRef() {
        ProviderProfile profile = providerProfileBuilder()
                .profileId(ProviderProfileId.of("system-openai-default"))
                .profileName("default")
                .provider("openai")
                .scope(ProviderConfigScope.SYSTEM)
                .scopeTargetId(null)
                .credentialRef(ProviderCredentialRef.builder()
                        .referenceId("cred-openai-system")
                        .credentialSource(CredentialSource.SYSTEM_SECRET)
                        .secretHint("sk-...7890")
                        .managed(true)
                        .legacy(false)
                        .attribute("tenant", "global")
                        .build())
                .build();
        AgentProviderProfilePo savedProfilePo = converter.toProfilePo(
                profile.toBuilder().provider("OpenAI").build(),
                9201L,
                dbTimeProvider.now(),
                dbTimeProvider.now(),
                null);
        AgentProviderProfileCredentialPo savedCredentialPo = converter.toCredentialPo(
                9301L,
                9201L,
                profile.getCredentialRef(),
                dbTimeProvider.now(),
                dbTimeProvider.now(),
                null);
        when(profileMapper.selectOneByQuery(any())).thenReturn(null);
        when(credentialMapper.selectOneByQuery(any())).thenReturn(null, savedCredentialPo);
        when(profileMapper.selectListByQuery(any())).thenReturn(List.of(savedProfilePo));

        ProviderProfile saved = repository.save(profile);
        List<ProviderProfile> loaded = repository.findActiveByScopeAndProvider(ProviderConfigScope.SYSTEM, null, "OpenAI");

        ArgumentCaptor<AgentProviderProfilePo> profileCaptor = ArgumentCaptor.forClass(AgentProviderProfilePo.class);
        verify(profileMapper).insert(profileCaptor.capture());
        assertEquals("OpenAI", profileCaptor.getValue().getProvider());
        assertEquals("OpenAI", saved.getProvider());
        assertEquals(1, loaded.size());
        assertNotNull(loaded.get(0).getCredentialRef());
        assertEquals("cred-openai-system", loaded.get(0).getCredentialRef().getReferenceId());
        verify(credentialMapper).insert(any(AgentProviderProfileCredentialPo.class));
    }

    /**
     * 验证 workspace 查询只返回 enabled profile，禁用记录不会泄漏给上层。
     */
    @Test
    void shouldFilterDisabledProfilesForWorkspaceQuery() {
        AgentProviderProfilePo enabledProfilePo = converter.toProfilePo(
                providerProfileBuilder()
                        .profileId(ProviderProfileId.of("workspace-ws-001-openai-default"))
                        .profileName("default")
                        .provider("OpenAI")
                        .scope(ProviderConfigScope.WORKSPACE)
                        .scopeTargetId("ws-001")
                        .build(),
                9202L,
                dbTimeProvider.now(),
                dbTimeProvider.now(),
                null);
        AgentProviderProfilePo disabledProfilePo = converter.toProfilePo(
                providerProfileBuilder()
                        .profileId(ProviderProfileId.of("workspace-ws-001-openai-disabled"))
                        .profileName("disabled")
                        .provider("OpenAI")
                        .scope(ProviderConfigScope.WORKSPACE)
                        .scopeTargetId("ws-001")
                        .enabled(false)
                        .build(),
                9203L,
                dbTimeProvider.now(),
                dbTimeProvider.now(),
                null);
        AgentProviderProfileCredentialPo enabledCredentialPo = converter.toCredentialPo(
                9302L,
                9202L,
                ProviderCredentialRef.builder()
                        .referenceId("cred-openai-workspace")
                        .credentialSource(CredentialSource.WORKSPACE_SECRET)
                        .secretHint("sk-...1234")
                        .managed(true)
                        .legacy(false)
                        .build(),
                dbTimeProvider.now(),
                dbTimeProvider.now(),
                null);
        when(profileMapper.selectListByQuery(any())).thenReturn(List.of(enabledProfilePo, disabledProfilePo));
        when(credentialMapper.selectOneByQuery(any())).thenReturn(enabledCredentialPo);

        List<ProviderProfile> loaded = repository.findActiveByScopeAndProvider(
                ProviderConfigScope.WORKSPACE,
                "ws-001",
                "OpenAI");

        assertEquals(1, loaded.size());
        assertTrue(loaded.get(0).isEnabled());
        assertEquals("ws-001", loaded.get(0).getScopeTargetId());
        verify(credentialMapper, times(1)).selectOneByQuery(any());
    }

    /**
     * 构造基础 profile，复用 endpoint 与默认行为，避免每个测试重复铺开样板字段。
     */
    private ProviderProfile.ProviderProfileBuilder providerProfileBuilder() {
        return ProviderProfile.builder()
                .defaultModel("gpt-4o")
                .enabled(true)
                .endpoint(ProviderEndpoint.builder()
                        .baseUrl("https://api.openai.com/v1")
                        .defaultHeader("OpenAI-Beta", "assistants=v2")
                        .openAiCompatible(true)
                        .localRuntime(false)
                        .build())
                .fallbackAllowed(true)
                .dynamicModelDiscoveryAllowed(true);
    }
}
