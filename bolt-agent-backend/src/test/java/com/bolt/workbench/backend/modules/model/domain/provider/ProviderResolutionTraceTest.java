package com.bolt.workbench.backend.modules.model.domain.provider;

import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProviderResolutionTraceTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void shouldAppendMultipleResolutionStepsAndKeepSelectionSummary() throws Exception {
        // trace 需要能按顺序记录多步解析，并在最后挂上命中原因与 credential 来源。
        ProviderResolutionTrace trace = ProviderResolutionTrace.builder()
                .legacyPriorityMode("after-profile")
                .build()
                .appendStep(ProviderResolutionStep.builder()
                        .order(1)
                        .scope(ProviderConfigScope.REQUEST)
                        .source("providerConfigRef")
                        .referenceId("request-profile")
                        .reason("request did not specify providerConfigRef")
                        .matched(false)
                        .selected(false)
                        .legacy(false)
                        .build())
                .appendStep(ProviderResolutionStep.builder()
                        .order(2)
                        .scope(ProviderConfigScope.WORKSPACE)
                        .source("workspace-profile")
                        .referenceId("workspace-openai")
                        .reason("workspace profile matched provider and model")
                        .matched(true)
                        .selected(true)
                        .legacy(false)
                        .credentialSource(CredentialSource.WORKSPACE_SECRET)
                        .credentialRefId("cred-openai-workspace")
                        .secretHint("sk-...1234")
                        .build())
                .withSelection(
                        "workspace profile matched provider and model",
                        CredentialSource.WORKSPACE_SECRET,
                        "cred-openai-workspace",
                        "sk-...1234",
                        ProviderConfigScope.WORKSPACE,
                        false);

        String json = objectMapper.writeValueAsString(trace);

        assertEquals(2, trace.getSteps().size());
        assertEquals("workspace profile matched provider and model", trace.getSelectedReason());
        assertEquals(CredentialSource.WORKSPACE_SECRET, trace.getCredentialSource());
        assertEquals(ProviderConfigScope.WORKSPACE, trace.getResolvedScope());
        assertFalse(trace.isLegacyUsed());
        assertTrue(json.contains("workspace-openai"));
        assertFalse(json.contains("sk-live-secret"));
    }

    @Test
    void shouldKeepLegacySignalWithoutPlaintextCredential() throws Exception {
        // legacy 命中也只能保留脱敏提示，不能把明文 credential 放进 trace。
        ProviderResolutionTrace trace = ProviderResolutionTrace.builder()
                .legacyPriorityMode("after-profile")
                .step(ProviderResolutionStep.builder()
                        .order(1)
                        .scope(ProviderConfigScope.LEGACY)
                        .source("legacy-cookie")
                        .reason("legacy cookie used as final fallback")
                        .matched(true)
                        .selected(true)
                        .legacy(true)
                        .credentialSource(CredentialSource.LEGACY_COOKIE)
                        .credentialRefId("cookie-openai")
                        .secretHint("sk-...5678")
                        .build())
                .selectedReason("legacy cookie used as final fallback")
                .credentialSource(CredentialSource.LEGACY_COOKIE)
                .credentialRefId("cookie-openai")
                .secretHint("sk-...5678")
                .resolvedScope(ProviderConfigScope.LEGACY)
                .legacyUsed(true)
                .build();

        String json = objectMapper.writeValueAsString(trace);

        assertTrue(trace.isLegacyUsed());
        assertTrue(json.contains("\"legacyUsed\":true"));
        assertFalse(json.contains("sk-live-secret"));
    }
}
