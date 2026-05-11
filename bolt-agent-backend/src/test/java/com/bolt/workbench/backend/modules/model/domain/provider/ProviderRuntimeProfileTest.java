package com.bolt.workbench.backend.modules.model.domain.provider;

import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.domain.credential.ProviderCredentialRef;
import com.bolt.workbench.backend.modules.model.domain.credential.ProviderRuntimeCredential;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProviderRuntimeProfileTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void shouldCoverContractRequiredRuntimeFields() throws Exception {
        // 运行时画像必须完整表达 provider/model/credential/策略/trace 等契约字段。
        ProviderRuntimeProfile profile = ProviderRuntimeProfile.builder()
                .provider("OpenAI")
                .model("gpt-4o")
                .profileId(ProviderProfileId.of("workspace-openai"))
                .resolvedScope(ProviderConfigScope.WORKSPACE)
                .endpoint(ProviderEndpoint.builder()
                        .baseUrl("https://api.openai.com/v1")
                        .defaultHeader("OpenAI-Beta", "assistants=v2")
                        .openAiCompatible(true)
                        .localRuntime(false)
                        .build())
                .credentialRef(ProviderCredentialRef.builder()
                        .referenceId("cred-openai-workspace")
                        .credentialSource(CredentialSource.WORKSPACE_SECRET)
                        .secretHint("sk-...1234")
                        .managed(true)
                        .legacy(false)
                        .build())
                .runtimeCredential(ProviderRuntimeCredential.builder()
                        .provider("OpenAI")
                        .source(CredentialSource.WORKSPACE_SECRET)
                        .credentialRefId("cred-openai-workspace")
                        .secretHint("sk-...1234")
                        .apiKey("sk-live-secret")
                        .build())
                .capability(ModelCapabilityProfile.unknown("OpenAI", "gpt-4o"))
                .timeoutPolicy(ProviderTimeoutPolicy.builder()
                        .connectTimeout(Duration.ofSeconds(5))
                        .requestTimeout(Duration.ofSeconds(30))
                        .build())
                .retryPolicy(ProviderRetryPolicy.builder()
                        .enabled(Boolean.TRUE)
                        .maxAttempts(3)
                        .retryableStatusCode(429)
                        .build())
                .fallbackPolicy(ProviderFallbackPolicy.builder()
                        .enabled(Boolean.TRUE)
                        .fallbackProvider("OpenRouter")
                        .fallbackModel("openai/gpt-4o")
                        .allowLegacyCredentialFallback(Boolean.FALSE)
                        .build())
                .dynamicModelDiscoveryAllowed(Boolean.TRUE)
                .fallbackAllowed(Boolean.TRUE)
                .resolutionTrace(ProviderResolutionTrace.builder()
                        .resolvedScope(ProviderConfigScope.WORKSPACE)
                        .credentialSource(CredentialSource.WORKSPACE_SECRET)
                        .credentialRefId("cred-openai-workspace")
                        .secretHint("sk-...1234")
                        .selectedReason("workspace profile matched explicit provider")
                        .legacyUsed(false)
                        .legacyPriorityMode("after-profile")
                        .build())
                .providerOption("organization", "bolt")
                .build();

        String json = objectMapper.writeValueAsString(profile);

        assertEquals("OpenAI", profile.getProvider());
        assertEquals("gpt-4o", profile.getModel());
        assertEquals(ProviderConfigScope.WORKSPACE, profile.getResolvedScope());
        assertNotNull(profile.getCredentialRef());
        assertNotNull(profile.getRuntimeCredential());
        assertNotNull(profile.getCapability());
        assertTrue(profile.getTimeoutPolicy().isConfigured());
        assertTrue(profile.usesLegacyResolution() == false);
        assertTrue(json.contains("\"provider\":\"OpenAI\""));
        assertFalse(json.contains("runtimeCredential"));
        assertFalse(json.contains("sk-live-secret"));
    }

    @Test
    void shouldRecognizeLegacyResolutionFromTrace() {
        // legacy 标记应从 trace 派生，避免调用方再做重复判断。
        ProviderRuntimeProfile profile = ProviderRuntimeProfile.builder()
                .provider("OpenAI")
                .model("gpt-4o-mini")
                .resolutionTrace(ProviderResolutionTrace.builder()
                        .resolvedScope(ProviderConfigScope.LEGACY)
                        .legacyUsed(true)
                        .legacyPriorityMode("after-profile")
                        .build())
                .build();

        assertTrue(profile.usesLegacyResolution());
    }
}
