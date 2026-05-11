package com.bolt.workbench.backend.modules.model.application.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.ProviderConfigRefDto;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.model.application.ProviderApplicationService;
import com.bolt.workbench.backend.modules.model.application.capability.DefaultModelCapabilityApplicationService;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityValidationMode;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityValidationResult;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityValidationService;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityViolation;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityWarning;
import com.bolt.workbench.backend.modules.model.application.credential.ProviderCredentialResolutionResult;
import com.bolt.workbench.backend.modules.model.application.credential.ProviderCredentialResolutionService;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.domain.ProviderCapabilities;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilityConfidence;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.capability.CodingCapability;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilitySource;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelLifecycleStatus;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.domain.credential.ProviderCredentialRef;
import com.bolt.workbench.backend.modules.model.domain.credential.ProviderRuntimeCredential;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderConfigScope;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderEndpoint;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfile;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfileId;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderResolutionTrace;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderRuntimeConfig;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class DefaultProviderRuntimeResolutionServiceTest {

    private final ProviderApplicationService providerApplicationService = Mockito.mock(ProviderApplicationService.class);
    private final ProviderProfileCandidateLoader candidateLoader = Mockito.mock(ProviderProfileCandidateLoader.class);
    private final ProviderCredentialResolutionService credentialResolutionService =
            Mockito.mock(ProviderCredentialResolutionService.class);
    private final DefaultModelCapabilityApplicationService capabilityApplicationService =
            Mockito.mock(DefaultModelCapabilityApplicationService.class);
    private final ModelCapabilityValidationService validationService = Mockito.mock(ModelCapabilityValidationService.class);

    private final DefaultProviderRuntimeResolutionService service = new DefaultProviderRuntimeResolutionService(
            providerApplicationService,
            candidateLoader,
            new ProviderProfileSelector(),
            new ProviderEndpointResolver(),
            new ProviderResolutionTraceBuilder(),
            credentialResolutionService,
            capabilityApplicationService,
            validationService);

    @Test
    void shouldPreferWorkspaceProfileBeforeSystemFallback() {
        ModelProvider provider = provider("OpenAI", false, true);
        ProviderProfile workspaceProfile = profile("workspace-openai-default", ProviderConfigScope.WORKSPACE, "ws-001", "gpt-4.1");
        ProviderProfile systemProfile = profile("system-openai-default", ProviderConfigScope.SYSTEM, null, "gpt-4o");
        ProviderCredentialResolutionResult credentialResult = credentialResult(
                workspaceProfile.getProfileId(),
                "https://workspace.example.com/v1",
                CredentialSource.PROFILE_REFERENCE,
                false,
                "sk-...1234",
                "sk-live-secret");

        when(providerApplicationService.requireProvider("OpenAI")).thenReturn(provider);
        when(candidateLoader.load(any(), eq("OpenAI"))).thenReturn(List.of(
                ProviderProfileCandidate.builder().profile(workspaceProfile).scope(ProviderConfigScope.WORKSPACE).priority(0).build(),
                ProviderProfileCandidate.builder().profile(systemProfile).scope(ProviderConfigScope.SYSTEM).priority(1).systemFallback(true).build()));
        when(credentialResolutionService.resolve(any())).thenReturn(credentialResult);
        when(capabilityApplicationService.getCapability("OpenAI", "gpt-4.1")).thenReturn(capabilityProfile("OpenAI", "gpt-4.1"));
        when(validationService.validate(eq("OpenAI"), eq("gpt-4.1"), any(), any(), eq("warn")))
                .thenReturn(ModelCapabilityValidationResult.empty());

        ProviderRuntimeResolutionResult result = service.resolve(ProviderRuntimeResolutionCommand.builder()
                .requestContext(requestContext("ws-001"))
                .modelSelection(new ModelSelection("OpenAI", "gpt-4.1"))
                .useCase(ProviderRuntimeUseCase.LLM_CALL)
                .validationMode("warn")
                .requestBody(Map.of())
                .build());

        assertEquals("workspace-openai-default", result.getRuntimeProfile().getProfileId().getValue());
        assertEquals(ProviderConfigScope.WORKSPACE, result.getRuntimeProfile().getResolvedScope());
        assertEquals("https://workspace.example.com/v1", result.getRuntimeProfile().getEndpoint().getBaseUrl());
    }

    @Test
    void shouldFallbackToLegacyCredentialWhenNoProfileExists() {
        ModelProvider provider = provider("OpenAI", false, true);
        ProviderCredentialResolutionResult credentialResult = credentialResult(
                null,
                "https://legacy.example.com/v1",
                CredentialSource.LEGACY_COOKIE,
                true,
                "sk-...5678",
                "sk-legacy-secret");

        when(providerApplicationService.requireProvider("OpenAI")).thenReturn(provider);
        when(candidateLoader.load(any(), eq("OpenAI"))).thenReturn(List.of());
        when(credentialResolutionService.resolve(any())).thenReturn(credentialResult);
        when(capabilityApplicationService.getCapability("OpenAI", "gpt-4o")).thenReturn(capabilityProfile("OpenAI", "gpt-4o"));
        when(validationService.validate(eq("OpenAI"), eq("gpt-4o"), any(), any(), eq("warn")))
                .thenReturn(ModelCapabilityValidationResult.empty());

        ProviderRuntimeResolutionResult result = service.resolve(ProviderRuntimeResolutionCommand.builder()
                .requestContext(requestContext(null))
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o"))
                .useCase(ProviderRuntimeUseCase.CHAT_STREAM)
                .validationMode("warn")
                .requestBody(Map.of())
                .build());

        assertNull(result.getRuntimeProfile().getProfileId());
        assertEquals(ProviderConfigScope.LEGACY, result.getRuntimeProfile().getResolvedScope());
        assertTrue(result.getRuntimeProfile().usesLegacyResolution());
        assertFalse(result.getRuntimeProfile().getResolutionTrace().toString().contains("sk-legacy-secret"));
        assertFalse(result.getRuntimeProfile().toString().contains("sk-legacy-secret"));
    }

    @Test
    void shouldUseProviderConfigRefAndDefaultModelWhenSelectionIsIncomplete() {
        ModelProvider provider = provider("OpenAI", false, true);
        ProviderProfile systemProfile = profile("system-openai-default", ProviderConfigScope.SYSTEM, null, "gpt-4.1-mini");
        ProviderCredentialResolutionResult credentialResult = credentialResult(
                systemProfile.getProfileId(),
                "https://system.example.com/v1",
                CredentialSource.PROFILE_REFERENCE,
                false,
                "sk-...1234",
                "sk-system-secret");

        when(providerApplicationService.requireProvider("OpenAI")).thenReturn(provider);
        when(candidateLoader.load(any(), eq("OpenAI"))).thenReturn(List.of(
                ProviderProfileCandidate.builder().profile(systemProfile).scope(ProviderConfigScope.SYSTEM).priority(0).build()));
        when(credentialResolutionService.resolve(any())).thenReturn(credentialResult);
        when(capabilityApplicationService.getCapability("OpenAI", "gpt-4.1-mini"))
                .thenReturn(capabilityProfile("OpenAI", "gpt-4.1-mini"));
        when(validationService.validate(eq("OpenAI"), eq("gpt-4.1-mini"), any(), any(), eq("warn")))
                .thenReturn(ModelCapabilityValidationResult.empty());

        ProviderRuntimeResolutionResult result = service.resolve(ProviderRuntimeResolutionCommand.builder()
                .requestContext(requestContext(null))
                .modelSelection(new ModelSelection(null, null))
                .providerConfigRef(new ProviderConfigRefDto("OpenAI", "default"))
                .useCase(ProviderRuntimeUseCase.PROMPT_ENHANCEMENT)
                .validationMode("warn")
                .requestBody(Map.of())
                .build());

        assertEquals("OpenAI", result.getRuntimeProfile().getProvider());
        assertEquals("gpt-4.1-mini", result.getRuntimeProfile().getModel());
        assertEquals(ProviderConfigScope.SYSTEM, result.getRuntimeProfile().getResolvedScope());
    }

    @Test
    void shouldFailOnStrictCapabilityViolation() {
        ModelProvider provider = provider("OpenAI", false, true);
        ProviderCredentialResolutionResult credentialResult = credentialResult(
                null,
                "https://legacy.example.com/v1",
                CredentialSource.LEGACY_COOKIE,
                true,
                "sk-...5678",
                "sk-legacy-secret");
        ModelCapabilityValidationResult validationResult = ModelCapabilityValidationResult.builder()
                .violation(ModelCapabilityViolation.builder()
                        .code("model.capability.unsupported")
                        .fieldName("streaming")
                        .message("streaming 不满足要求")
                        .build())
                .build();

        when(providerApplicationService.requireProvider("OpenAI")).thenReturn(provider);
        when(candidateLoader.load(any(), eq("OpenAI"))).thenReturn(List.of());
        when(credentialResolutionService.resolve(any())).thenReturn(credentialResult);
        when(capabilityApplicationService.getCapability("OpenAI", "gpt-4o")).thenReturn(capabilityProfile("OpenAI", "gpt-4o"));
        when(validationService.validate(eq("OpenAI"), eq("gpt-4o"), any(), any(), eq("strict")))
                .thenReturn(validationResult);
        when(validationService.resolveMode("strict")).thenReturn(ModelCapabilityValidationMode.STRICT);

        BizException exception = assertThrows(BizException.class, () -> service.resolve(ProviderRuntimeResolutionCommand.builder()
                .requestContext(requestContext(null))
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o"))
                .useCase(ProviderRuntimeUseCase.CHAT_STREAM)
                .validationMode("strict")
                .requestBody(Map.of())
                .build()));

        assertEquals(ModelCapabilityValidationService.CAPABILITY_VIOLATION_CODE, exception.getCode());
    }

    @Test
    void shouldKeepWarningsInWarnModeWithoutBlocking() {
        ModelProvider provider = provider("OpenAI", false, true);
        ProviderCredentialResolutionResult credentialResult = credentialResult(
                null,
                "https://legacy.example.com/v1",
                CredentialSource.LEGACY_COOKIE,
                true,
                "sk-...5678",
                "sk-legacy-secret");
        ModelCapabilityValidationResult validationResult = ModelCapabilityValidationResult.builder()
                .warning(ModelCapabilityWarning.builder()
                        .code("model.capability.unknown")
                        .fieldName("streaming")
                        .message("streaming 未声明")
                        .build())
                .build();

        when(providerApplicationService.requireProvider("OpenAI")).thenReturn(provider);
        when(candidateLoader.load(any(), eq("OpenAI"))).thenReturn(List.of());
        when(credentialResolutionService.resolve(any())).thenReturn(credentialResult);
        when(capabilityApplicationService.getCapability("OpenAI", "gpt-4o")).thenReturn(capabilityProfile("OpenAI", "gpt-4o"));
        when(validationService.validate(eq("OpenAI"), eq("gpt-4o"), any(), any(), eq("warn")))
                .thenReturn(validationResult);

        ProviderRuntimeResolutionResult result = service.resolve(ProviderRuntimeResolutionCommand.builder()
                .requestContext(requestContext(null))
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o"))
                .useCase(ProviderRuntimeUseCase.LLM_CALL)
                .validationMode("warn")
                .requestBody(Map.of())
                .build());

        assertSame(validationResult, result.getValidationResult());
        assertTrue(result.getValidationResult().hasWarnings());
    }

    @Test
    void shouldSurfaceCredentialErrorsWithoutPlaintextLeakage() {
        ModelProvider provider = provider("OpenAI", false, true);
        BizException credentialMissing = new BizException(
                ErrorCodes.CREDENTIAL_NOT_FOUND,
                "Invalid or missing API key");

        when(providerApplicationService.requireProvider("OpenAI")).thenReturn(provider);
        when(candidateLoader.load(any(), eq("OpenAI"))).thenReturn(List.of());
        when(credentialResolutionService.resolve(any())).thenThrow(credentialMissing);

        BizException exception = assertThrows(BizException.class, () -> service.resolve(ProviderRuntimeResolutionCommand.builder()
                .requestContext(requestContext(null))
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o"))
                .useCase(ProviderRuntimeUseCase.LLM_CALL)
                .validationMode("warn")
                .requestBody(Map.of())
                .build()));

        assertEquals(ErrorCodes.CREDENTIAL_NOT_FOUND, exception.getCode());
        assertFalse(exception.toString().contains("sk-"));
    }

    private RequestContext requestContext(String workspaceId) {
        return new RequestContext("trace-1", "request-1", null, workspaceId, null, Map.of(), Map.of());
    }

    private ModelProvider provider(String name, boolean localRuntime, boolean dynamicModels) {
        ModelProvider provider = Mockito.mock(ModelProvider.class);
        when(provider.name()).thenReturn(name);
        when(provider.runtimeConfig()).thenReturn(ProviderRuntimeConfig.builder()
                .defaultBaseUrl("https://provider-default.example.com/v1")
                .credentialOptional(localRuntime)
                .build());
        when(provider.capabilities()).thenReturn(new ProviderCapabilities(dynamicModels, true, true, true, localRuntime, true));
        return provider;
    }

    private ProviderProfile profile(String profileId, ProviderConfigScope scope, String scopeTargetId, String defaultModel) {
        return ProviderProfile.builder()
                .profileId(ProviderProfileId.of(profileId))
                .profileName("default")
                .provider("OpenAI")
                .defaultModel(defaultModel)
                .scope(scope)
                .scopeTargetId(scopeTargetId)
                .enabled(true)
                .endpoint(ProviderEndpoint.builder()
                        .baseUrl(scope == ProviderConfigScope.WORKSPACE
                                ? "https://workspace.example.com/v1"
                                : "https://system.example.com/v1")
                        .openAiCompatible(true)
                        .localRuntime(false)
                        .build())
                .build();
    }

    private ProviderCredentialResolutionResult credentialResult(
            ProviderProfileId profileId,
            String baseUrl,
            CredentialSource source,
            boolean legacyUsed,
            String secretHint,
            String plaintextSecret) {
        ProviderCredentialRef credentialRef = ProviderCredentialRef.builder()
                .referenceId(profileId == null ? "legacy:" + source.name().toLowerCase() : "profile:" + profileId.getValue())
                .credentialSource(source)
                .secretHint(secretHint)
                .managed(profileId != null)
                .legacy(profileId == null)
                .build();
        return ProviderCredentialResolutionResult.builder()
                .provider("OpenAI")
                .profileId(profileId)
                .baseUrl(baseUrl)
                .enabled(Boolean.TRUE)
                .credentialRef(credentialRef)
                .runtimeCredential(ProviderRuntimeCredential.builder()
                        .provider("OpenAI")
                        .source(source)
                        .credentialRefId(credentialRef.getReferenceId())
                        .secretHint(secretHint)
                        .apiKey(plaintextSecret)
                        .build())
                .credentialSource(source)
                .resolutionTrace(ProviderResolutionTrace.builder()
                        .legacyPriorityMode("after-profile")
                        .resolvedScope(profileId == null ? ProviderConfigScope.LEGACY : ProviderConfigScope.WORKSPACE)
                        .legacyUsed(legacyUsed)
                        .secretHint(secretHint)
                        .credentialRefId(credentialRef.getReferenceId())
                        .credentialSource(source)
                        .selectedReason(profileId == null ? "legacy-fallback" : "profile-selected")
                        .build())
                .credentialOptional(false)
                .rawSetting("baseUrl", baseUrl)
                .build();
    }

    private ModelCapabilityProfile capabilityProfile(String provider, String model) {
        return ModelCapabilityProfile.builder()
                .provider(provider)
                .model(model)
                .streaming(CapabilitySupport.SUPPORTED)
                .toolCalling(CapabilitySupport.SUPPORTED)
                .structuredOutput(CapabilitySupport.SUPPORTED)
                .jsonMode(CapabilitySupport.SUPPORTED)
                .vision(CapabilitySupport.UNKNOWN)
                .imageInput(CapabilitySupport.UNKNOWN)
                .imageOutput(CapabilitySupport.UNKNOWN)
                .reasoning(CapabilitySupport.SUPPORTED)
                .embeddings(CapabilitySupport.UNKNOWN)
                .rerank(CapabilitySupport.UNKNOWN)
                .contextWindow(128000)
                .maxOutputTokens(16384)
                .codingCapability(CodingCapability.builder()
                        .recommended(true)
                        .confidence(CapabilityConfidence.VERIFIED)
                        .rationale("适合编码")
                        .build())
                .lifecycleStatus(ModelLifecycleStatus.AVAILABLE)
                .capabilityConfidence(CapabilityConfidence.VERIFIED)
                .capabilitySource(ModelCapabilitySource.STATIC_CATALOG)
                .build();
    }
}
