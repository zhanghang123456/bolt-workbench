package com.bolt.workbench.backend.modules.model.application.credential;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.common.constants.HeaderNames;
import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.ProviderConfigRefDto;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.config.ProviderResolutionConfig;
import com.bolt.workbench.backend.contract.parser.BoltContractCookieParser;
import com.bolt.workbench.backend.modules.model.contract.parser.ProviderSettingCookieParser;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.domain.credential.ProviderCredentialRef;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderConfigScope;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderEndpoint;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfile;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfileId;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CookieCredentialResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CredentialRedactor;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.EnvCredentialResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.HeaderCredentialResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderDefaultCredentialResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderProfileCredentialResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderRuntimeConfig;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.RequestBodyCredentialResolver;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class ProviderCredentialResolutionServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 验证 after-profile 默认模式下，profile ref 会优先占位，而 legacy secret 只补充运行时鉴权材料。
     */
    @Test
    void shouldPreferProfileRefBeforeLegacyCredentialByDefault() {
        ProviderCredentialResolutionResult result = createService(ProviderResolutionConfig.LegacyPriority.AFTER_PROFILE)
                .resolve(ProviderCredentialResolutionCommand.builder()
                        .provider("LMStudio")
                        .requestContext(emptyRequestContext())
                        .requestBody(Map.of("provider", "LMStudio", "apiKey", "sk-body-secret"))
                        .runtimeConfig(ProviderRuntimeConfig.builder()
                                .defaultBaseUrl("http://localhost:1234")
                                .credentialOptional(true)
                                .build())
                        .profileCandidates(List.of(localProfile("LMStudio")))
                        .providerConfigRef(new ProviderConfigRefDto("LMStudio", "default"))
                        .build());

        assertEquals("profile-lmstudio-default", result.getCredentialRef().getReferenceId());
        assertEquals(CredentialSource.REQUEST_BODY, result.getCredentialSource());
        assertEquals("sk-body-secret", result.getRuntimeCredential().getApiKey());
        assertTrue(result.isResolved());
        assertTrue(result.isLegacy());
        assertTrue(result.getResolutionTrace().getSteps().get(0).isSelected());
        assertFalse(result.getResolutionTrace().getSteps().get(1).isSelected());
    }

    /**
     * 验证 before-profile 兼容模式不再改变契约顺序，legacy 只补运行时鉴权材料。
     */
    @Test
    void shouldKeepContractOrderWhenLegacyBeforeProfileConfigured() {
        ProviderCredentialResolutionResult result = createService(ProviderResolutionConfig.LegacyPriority.BEFORE_PROFILE)
                .resolve(ProviderCredentialResolutionCommand.builder()
                        .provider("LMStudio")
                        .requestContext(emptyRequestContext())
                        .requestBody(Map.of("provider", "LMStudio", "apiKey", "sk-before-secret"))
                        .runtimeConfig(ProviderRuntimeConfig.builder()
                                .defaultBaseUrl("http://localhost:1234")
                                .credentialOptional(true)
                                .build())
                        .profileCandidates(List.of(localProfile("LMStudio")))
                        .build());

        assertEquals("profile-lmstudio-default", result.getCredentialRef().getReferenceId());
        assertEquals(CredentialSource.REQUEST_BODY, result.getCredentialSource());
        assertEquals("sk-before-secret", result.getRuntimeCredential().getApiKey());
        assertTrue(result.isLegacy());
        assertTrue(result.getResolutionTrace().getSteps().get(0).isSelected());
        assertFalse(result.getResolutionTrace().getSteps().get(1).isSelected());
    }

    /**
     * 验证 disabled 模式会彻底跳过 legacy resolver，只保留 profile 与 no-auth 运行时事实。
     */
    @Test
    void shouldSkipLegacyCredentialWhenLegacyPriorityDisabled() {
        ProviderCredentialResolutionResult result = createService(ProviderResolutionConfig.LegacyPriority.DISABLED)
                .resolve(ProviderCredentialResolutionCommand.builder()
                        .provider("LMStudio")
                        .requestContext(emptyRequestContext())
                        .requestBody(Map.of("provider", "LMStudio", "apiKey", "sk-disabled-secret"))
                        .runtimeConfig(ProviderRuntimeConfig.builder()
                                .defaultBaseUrl("http://localhost:1234")
                                .credentialOptional(true)
                                .build())
                        .profileCandidates(List.of(localProfile("LMStudio")))
                        .build());

        assertEquals("profile-lmstudio-default", result.getCredentialRef().getReferenceId());
        assertNull(result.getRuntimeCredential().getApiKey());
        assertEquals(CredentialSource.PROFILE_REFERENCE, result.getCredentialSource());
        assertEquals(3, result.getResolutionTrace().getSteps().size());
        assertFalse(result.isLegacy());
    }

    /**
     * 验证必需 credential 缺失时抛统一错误，消息与 details 都不包含明文 secret。
     */
    @Test
    void shouldReturnUnifiedCredentialMissingError() {
        BizException exception = assertThrows(BizException.class, () -> createService(ProviderResolutionConfig.LegacyPriority.AFTER_PROFILE)
                .resolve(ProviderCredentialResolutionCommand.builder()
                        .provider("OpenAI")
                        .requestContext(emptyRequestContext())
                        .requestBody(Map.of())
                        .runtimeConfig(ProviderRuntimeConfig.builder()
                                .apiTokenEnvKey("OPENAI_API_KEY")
                                .build())
                        .build()));

        assertEquals(ErrorCodes.CREDENTIAL_NOT_FOUND, exception.getCode());
        assertEquals("Invalid or missing API key", exception.getMessage());
        assertEquals("OpenAI", exception.getDetails().get("provider"));
        assertFalse(exception.getMessage().contains("sk-"));
        assertFalse(String.valueOf(exception.getDetails()).contains("sk-"));
    }

    /**
     * 验证 trace、safe ref 与运行时对象字符串都不会泄露明文，明文只保留在 runtimeCredential 字段里。
     */
    @Test
    void shouldNotExposePlaintextCredentialInTraceOrSafeObjects() {
        String plaintext = "sk-secret-12345";
        ProviderCredentialResolutionResult result = createService(ProviderResolutionConfig.LegacyPriority.AFTER_PROFILE)
                .resolve(ProviderCredentialResolutionCommand.builder()
                        .provider("LMStudio")
                        .requestContext(new RequestContext(
                                "trace-1",
                                "request-1",
                                null,
                                null,
                                null,
                                Map.of(HeaderNames.AUTHORIZATION, "Bearer " + plaintext),
                                Map.of()))
                        .requestBody(Map.of())
                        .runtimeConfig(ProviderRuntimeConfig.builder()
                                .defaultBaseUrl("http://localhost:1234")
                                .credentialOptional(true)
                                .build())
                        .profileCandidates(List.of(localProfile("LMStudio")))
                        .build());

        assertEquals(plaintext, result.getRuntimeCredential().getApiKey());
        assertTrue(result.isLegacy());
        assertFalse(result.getResolutionTrace().toString().contains(plaintext));
        assertFalse(result.getCredentialRef().toString().contains(plaintext));
        assertFalse(result.getRuntimeCredential().toString().contains(plaintext));
        assertNotNull(result.getRuntimeCredential().getSecretHint());
    }

    /**
     * 统一构造 service 依赖，确保测试覆盖真实 resolver 组合而不是手写 stub 逻辑。
     */
    private DefaultProviderCredentialResolutionService createService(ProviderResolutionConfig.LegacyPriority legacyPriority) {
        ProviderResolutionConfig config = new ProviderResolutionConfig();
        config.setLegacyPriority(legacyPriority);
        CredentialRedactor redactor = new CredentialRedactor();
        return new DefaultProviderCredentialResolutionService(
                config,
                new ProviderCredentialResolverProperties(),
                new ProviderProfileCredentialResolver(),
                new RequestBodyCredentialResolver(),
                new HeaderCredentialResolver(),
                new CookieCredentialResolver(
                        new BoltContractCookieParser(objectMapper),
                        new ProviderSettingCookieParser(objectMapper)),
                new EnvCredentialResolver(new MockEnvironment()),
                new ProviderDefaultCredentialResolver(),
                redactor);
    }

    /**
     * 构造最小 local no-auth profile，供验证 profile ref 与 runtime fact 的组合行为。
     */
    private ProviderProfile localProfile(String provider) {
        return ProviderProfile.builder()
                .profileId(ProviderProfileId.of("profile-lmstudio-default"))
                .profileName("default")
                .provider(provider)
                .scope(ProviderConfigScope.WORKSPACE)
                .scopeTargetId("ws-001")
                .enabled(true)
                .endpoint(ProviderEndpoint.builder()
                        .baseUrl("http://localhost:1234")
                        .localRuntime(true)
                        .openAiCompatible(true)
                        .build())
                .credentialRef(ProviderCredentialRef.builder()
                        .referenceId("profile-lmstudio-default")
                        .credentialSource(CredentialSource.PROFILE_REFERENCE)
                        .secretHint("local-runtime")
                        .managed(true)
                        .legacy(false)
                        .build())
                .build();
    }

    /**
     * 统一提供空请求上下文，避免每个测试重复铺开 headers/cookies 样板。
     */
    private RequestContext emptyRequestContext() {
        return new RequestContext("trace-1", "request-1", null, "ws-001", null, Map.of(), Map.of());
    }
}
