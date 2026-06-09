package com.bolt.workbench.backend.modules.llm.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.model.application.fallback.ProviderTaskFallbackService;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilityConfidence;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.capability.CodingCapability;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilitySource;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelLifecycleStatus;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderFailureCategory;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderEndpoint;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import dev.langchain4j.model.chat.StreamingChatModel;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

class PromptEnhanceApplicationServiceTest {

    /**
     * 新增强链路应复用共享 streaming executor，并保持 raw token chunk 输出。
     */
    @Test
    void shouldPreparePromptEnhancementWithConfigOnlyBridge() {
        ConfigOnlyModelBridgeFactory bridgeFactory = Mockito.mock(ConfigOnlyModelBridgeFactory.class);
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        PromptTemplateApplicationService promptTemplateApplicationService = Mockito.mock(PromptTemplateApplicationService.class);
        ProviderTaskFallbackService fallbackService = Mockito.mock(ProviderTaskFallbackService.class);
        PromptEnhanceApplicationService service = new PromptEnhanceApplicationService(
                bridgeFactory,
                llmCallApplicationService,
                promptTemplateApplicationService,
                fallbackService);

        StreamingChatModel streamingChatModel = Mockito.mock(StreamingChatModel.class);
        ProviderRuntimeProfile runtimeProfile = ProviderRuntimeProfile.builder()
                .provider("OpenAI")
                .model("gpt-4.1")
                .endpoint(ProviderEndpoint.builder().baseUrl("https://api.openai.com/v1").openAiCompatible(true).build())
                .capability(ModelCapabilityProfile.builder()
                        .provider("OpenAI")
                        .model("gpt-4.1")
                        .streaming(CapabilitySupport.SUPPORTED)
                        .toolCalling(CapabilitySupport.UNKNOWN)
                        .structuredOutput(CapabilitySupport.UNKNOWN)
                        .jsonMode(CapabilitySupport.UNKNOWN)
                        .reasoning(CapabilitySupport.UNKNOWN)
                        .contextWindow(128000)
                        .maxOutputTokens(16384)
                        .codingCapability(CodingCapability.builder().recommended(true).confidence(CapabilityConfidence.VERIFIED).build())
                        .lifecycleStatus(ModelLifecycleStatus.AVAILABLE)
                        .capabilityConfidence(CapabilityConfidence.VERIFIED)
                        .capabilitySource(ModelCapabilitySource.STATIC_CATALOG)
                        .build())
                .build();
        LlmCallApplicationService.ResolvedModelBridge bridge = LlmCallApplicationService.ResolvedModelBridge.builder()
                .modelSelection(new ModelSelection("OpenAI", "gpt-4.1"))
                .modelInfo(new ModelInfo("gpt-4.1", "GPT-4.1", "OpenAI", 128000, 16384))
                .runtimeProfile(runtimeProfile)
                .streamingChatModel(streamingChatModel)
                .build();

        when(bridgeFactory.create("OpenAI", "gpt-4.1", true, ProviderRuntimeUseCase.PROMPT_ENHANCE)).thenReturn(bridge);
        when(llmCallApplicationService.resolveFinalOptions(eq(bridge.getModelInfo()), any(), eq(true)))
                .thenReturn(LlmExecutionOptions.builder().streamOutput(true).build());
        when(promptTemplateApplicationService.getEnhancerSystemPrompt()).thenReturn("enhancer-system");
        when(promptTemplateApplicationService.renderEnhancerUserPrompt("gpt-4.1", "OpenAI", "polish this prompt"))
                .thenReturn("enhancer-user");
        when(llmCallApplicationService.streamPreparedExecution(any(), any())).thenReturn(Flux.just("hel", "lo"));

        PromptEnhanceCommand command = PromptEnhanceCommand.builder()
                .requestContext(new RequestContext("trace-1", "request-1", null, null, null, Map.of(), Map.of()))
                .prompt("polish this prompt")
                .model("gpt-4.1")
                .providerName("OpenAI")
                .build();

        PromptEnhanceApplicationService.PreparedPromptEnhance prepared = service.prepare(command);
        assertEquals("polish this prompt", prepared.getOriginalPrompt());
        assertSame(streamingChatModel, prepared.getBridge().getStreamingChatModel());
        assertEquals("enhancer-system", prepared.getSystemPrompt());
        assertEquals("enhancer-user", prepared.getUserPrompt());

        StepVerifier.create(service.enhance(command))
                .expectNext("hel", "lo")
                .verifyComplete();

        ArgumentCaptor<LlmCallApplicationService.PreparedExecution> executionCaptor =
                ArgumentCaptor.forClass(LlmCallApplicationService.PreparedExecution.class);
        verify(llmCallApplicationService).streamPreparedExecution(executionCaptor.capture(), any());
        assertEquals(ProviderRuntimeUseCase.PROMPT_ENHANCE, executionCaptor.getValue().getUseCase());
        assertEquals("enhancer-system", executionCaptor.getValue().getPrompt().getSystem());
        assertEquals("enhancer-user", executionCaptor.getValue().getPrompt().getMessages().getFirst().getContent());
    }

    /**
     * 主模型失败时应尝试备用模型，备用成功后继续返回 raw token chunk。
     */
    @Test
    void shouldFallbackToBackupModelWhenPrimaryEnhancementFails() {
        ConfigOnlyModelBridgeFactory bridgeFactory = Mockito.mock(ConfigOnlyModelBridgeFactory.class);
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        PromptTemplateApplicationService promptTemplateApplicationService = Mockito.mock(PromptTemplateApplicationService.class);
        ProviderTaskFallbackService fallbackService = Mockito.mock(ProviderTaskFallbackService.class);
        PromptEnhanceApplicationService service = new PromptEnhanceApplicationService(
                bridgeFactory,
                llmCallApplicationService,
                promptTemplateApplicationService,
                fallbackService);

        LlmCallApplicationService.ResolvedModelBridge primaryBridge = bridge("OpenAI", "gpt-primary");
        LlmCallApplicationService.ResolvedModelBridge backupBridge = bridge("Anthropic", "claude-backup");
        when(bridgeFactory.create("OpenAI", "gpt-primary", true, ProviderRuntimeUseCase.PROMPT_ENHANCE))
                .thenReturn(primaryBridge);
        when(bridgeFactory.create("Anthropic", "claude-backup", true, ProviderRuntimeUseCase.PROMPT_ENHANCE))
                .thenReturn(backupBridge);
        when(llmCallApplicationService.resolveFinalOptions(any(), any(), eq(true)))
                .thenReturn(LlmExecutionOptions.builder().streamOutput(true).build());
        when(promptTemplateApplicationService.getEnhancerSystemPrompt()).thenReturn("enhancer-system");
        when(promptTemplateApplicationService.renderEnhancerUserPrompt(any(), any(), eq("keep this prompt")))
                .thenReturn("enhancer-user");
        when(llmCallApplicationService.streamPreparedExecution(any(), any()))
                .thenReturn(Flux.error(new IllegalStateException("primary failed")))
                .thenReturn(Flux.just("backup"));
        when(fallbackService.resolveBackupSelection(
                eq(ProviderRuntimeUseCase.PROMPT_ENHANCE),
                eq(primaryBridge.getRuntimeProfile()),
                eq(new ModelSelection("OpenAI", "gpt-primary")),
                eq("OpenAI")))
                .thenReturn(Optional.of(new ModelSelection("Anthropic", "claude-backup")));
        when(fallbackService.classify(any())).thenReturn(ProviderFailureCategory.UNKNOWN);

        StepVerifier.create(service.enhance(PromptEnhanceCommand.builder()
                        .requestContext(new RequestContext("trace-2", "request-2", null, null, null, Map.of(), Map.of()))
                        .prompt("keep this prompt")
                        .model("gpt-primary")
                        .providerName("OpenAI")
                        .build()))
                .expectNext("backup")
                .verifyComplete();

        verify(fallbackService).recordOutcome(any(), eq(ProviderRuntimeUseCase.PROMPT_ENHANCE), eq(primaryBridge.getRuntimeProfile()), any(), eq("OpenAI"), any(), any(), any(), any(), any());
    }

    private LlmCallApplicationService.ResolvedModelBridge bridge(String provider, String model) {
        StreamingChatModel streamingChatModel = Mockito.mock(StreamingChatModel.class);
        ProviderRuntimeProfile runtimeProfile = ProviderRuntimeProfile.builder()
                .provider(provider)
                .model(model)
                .endpoint(ProviderEndpoint.builder().baseUrl("https://example.test/v1").openAiCompatible(true).build())
                .capability(ModelCapabilityProfile.builder()
                        .provider(provider)
                        .model(model)
                        .streaming(CapabilitySupport.SUPPORTED)
                        .toolCalling(CapabilitySupport.UNKNOWN)
                        .structuredOutput(CapabilitySupport.UNKNOWN)
                        .jsonMode(CapabilitySupport.UNKNOWN)
                        .reasoning(CapabilitySupport.UNKNOWN)
                        .contextWindow(128000)
                        .maxOutputTokens(16384)
                        .codingCapability(CodingCapability.builder().recommended(true).confidence(CapabilityConfidence.VERIFIED).build())
                        .lifecycleStatus(ModelLifecycleStatus.AVAILABLE)
                        .capabilityConfidence(CapabilityConfidence.VERIFIED)
                        .capabilitySource(ModelCapabilitySource.STATIC_CATALOG)
                        .build())
                .build();
        return LlmCallApplicationService.ResolvedModelBridge.builder()
                .modelSelection(new ModelSelection(provider, model))
                .modelInfo(new ModelInfo(model, model, provider, 128000, 16384))
                .runtimeProfile(runtimeProfile)
                .streamingChatModel(streamingChatModel)
                .build();
    }
}
