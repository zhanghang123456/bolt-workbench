package com.bolt.workbench.backend.modules.llm.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.model.application.fallback.ProviderTaskFallbackProperties;
import com.bolt.workbench.backend.modules.model.application.fallback.ProviderTaskFallbackRecordCommand;
import com.bolt.workbench.backend.modules.model.application.fallback.ProviderTaskFallbackRecorder;
import com.bolt.workbench.backend.modules.model.application.fallback.ProviderTaskFallbackService;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.ReasoningModelPolicy;
import com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j.LangChain4jStreamingLlmExecutor;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.InMemoryPromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptTemplateRenderer;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilityConfidence;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.capability.CodingCapability;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilitySource;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelLifecycleStatus;
import com.bolt.workbench.backend.modules.model.domain.fallback.ProviderTaskFallbackOutcome;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderEndpoint;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import com.bolt.workbench.backend.modules.model.infrastructure.health.DefaultProviderFailureClassifier;
import dev.langchain4j.model.chat.StreamingChatModel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

class EnhancePromptApplicationServiceTest {

    /**
     * 验证 enhancer 会通过共享 bridge 指定 PROMPT_ENHANCE，并保持原有 raw token 输出行为。
     */
    @Test
    void shouldPrepareEnhancementWithPromptEnhancementUseCase() {
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        LangChain4jStreamingLlmExecutor streamingExecutor = Mockito.mock(LangChain4jStreamingLlmExecutor.class);
        PromptTemplateApplicationService promptTemplateApplicationService = new PromptTemplateApplicationService(
                new InMemoryPromptTemplateRepository(),
                new PromptTemplateRenderer());
        EnhancePromptApplicationService service = new EnhancePromptApplicationService(
                llmCallApplicationService,
                promptTemplateApplicationService,
                streamingExecutor);

        StreamingChatModel streamingChatModel = Mockito.mock(StreamingChatModel.class);
        ProviderRuntimeProfile runtimeProfile = ProviderRuntimeProfile.builder()
                .provider("OpenAI")
                .model("gpt-4.1")
                .endpoint(ProviderEndpoint.builder().baseUrl("https://api.openai.com/v1").openAiCompatible(true).build())
                .capability(ModelCapabilityProfile.builder()
                        .provider("OpenAI")
                        .model("gpt-4.1")
                        .streaming(CapabilitySupport.SUPPORTED)
                        .toolCalling(CapabilitySupport.SUPPORTED)
                        .structuredOutput(CapabilitySupport.SUPPORTED)
                        .jsonMode(CapabilitySupport.SUPPORTED)
                        .reasoning(CapabilitySupport.SUPPORTED)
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
                        .build())
                .build();
        LlmCallApplicationService.ResolvedModelBridge bridge = LlmCallApplicationService.ResolvedModelBridge.builder()
                .modelSelection(new ModelSelection("OpenAI", "gpt-4.1"))
                .modelInfo(new ModelInfo("gpt-4.1", "GPT-4.1", "OpenAI", 128000, 16384))
                .runtimeProfile(runtimeProfile)
                .streamingChatModel(streamingChatModel)
                .build();
        LlmExecutionOptions resolvedOptions = new ReasoningModelPolicy().normalize(
                "gpt-4.1",
                com.bolt.workbench.backend.modules.llm.domain.TokenLimitPolicy.ResolvedTokenLimit.builder()
                        .requestedTokens(16384)
                        .modelContextWindow(128000)
                        .completionLimit(16384)
                        .build(),
                new LlmExecutionOptions(null, null, null, null, null, false),
                true);

        when(llmCallApplicationService.resolveBridge(any(), any(), any(), any(), any(), eq(true), eq(ProviderRuntimeUseCase.PROMPT_ENHANCE)))
                .thenReturn(bridge);
        when(llmCallApplicationService.resolveFinalOptions(Mockito.same(bridge.getModelInfo()), any(), eq(true)))
                .thenReturn(resolvedOptions);
        when(llmCallApplicationService.streamPreparedExecution(any(), any())).thenReturn(Flux.just("enhanced", " prompt"));

        PromptEnhancementCommand command = PromptEnhancementCommand.builder()
                .requestContext(new RequestContext("trace-4", "req-4", null, null, null, Map.of(), Map.of()))
                .modelSelection(new ModelSelection("OpenAI", "gpt-4.1"))
                .providerName("OpenAI")
                .originalPrompt("polish this prompt")
                .options(new LlmExecutionOptions(null, null, null, null, null, false))
                .requestBodyApiKeys(Map.of("OpenAI", "sk-test"))
                .build();

        EnhancePromptApplicationService.PreparedPromptEnhancement prepared = service.prepareEnhancement(command);

        assertEquals("polish this prompt", prepared.getOriginalPrompt());
        assertSame(streamingChatModel, prepared.getBridge().getStreamingChatModel());
        assertFalse(prepared.getOptions().getReasoningModel());
        assertTrue(prepared.getOptions().getStreamOutput());
        assertTrue(prepared.getSystemPrompt().contains("ONLY contain the enhanced prompt text"));
        assertTrue(prepared.getUserPrompt().contains("[Model: gpt-4.1]"));
        assertTrue(prepared.getUserPrompt().contains("[Provider: OpenAI]"));
        assertTrue(prepared.getUserPrompt().contains("polish this prompt"));

        StepVerifier.create(service.enhance(command))
                .expectNext("enhanced", " prompt")
                .verifyComplete();

        ArgumentCaptor<LlmCallApplicationService.PreparedExecution> executionCaptor =
                ArgumentCaptor.forClass(LlmCallApplicationService.PreparedExecution.class);
        verify(llmCallApplicationService).streamPreparedExecution(executionCaptor.capture(), any());
        assertEquals(prepared.getSystemPrompt(), executionCaptor.getValue().getPrompt().getSystem());
        assertEquals(prepared.getUserPrompt(), executionCaptor.getValue().getPrompt().getMessages().get(0).getContent());
        assertEquals(ProviderRuntimeUseCase.PROMPT_ENHANCE, executionCaptor.getValue().getUseCase());
    }

    @Test
    void shouldFallbackToBackupModelWhenPromptEnhancePrimaryStreamFails() {
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        LangChain4jStreamingLlmExecutor streamingExecutor = Mockito.mock(LangChain4jStreamingLlmExecutor.class);
        PromptTemplateApplicationService promptTemplateApplicationService = new PromptTemplateApplicationService(
                new InMemoryPromptTemplateRepository(),
                new PromptTemplateRenderer());
        CapturingFallbackRecorder recorder = new CapturingFallbackRecorder();
        EnhancePromptApplicationService service = new EnhancePromptApplicationService(
                llmCallApplicationService,
                promptTemplateApplicationService,
                streamingExecutor,
                null,
                fallbackService(recorder));

        LlmCallApplicationService.ResolvedModelBridge primaryBridge = bridge("OpenAI", "gpt-primary");
        LlmCallApplicationService.ResolvedModelBridge backupBridge = bridge("Anthropic", "claude-backup");
        LlmExecutionOptions resolvedOptions = LlmExecutionOptions.builder().streamOutput(true).toolChoiceNone(true).build();
        when(llmCallApplicationService.resolveBridge(any(), any(), any(), any(), any(), eq(true), eq(ProviderRuntimeUseCase.PROMPT_ENHANCE)))
                .thenReturn(primaryBridge, backupBridge);
        when(llmCallApplicationService.resolveFinalOptions(any(), any(), eq(true))).thenReturn(resolvedOptions);
        when(llmCallApplicationService.streamPreparedExecution(any(), any()))
                .thenReturn(Flux.error(new IllegalStateException("timeout")))
                .thenReturn(Flux.just("backup enhanced"));

        PromptEnhancementCommand command = PromptEnhancementCommand.builder()
                .requestContext(new RequestContext("trace-fb", "req-fb", null, null, null, Map.of(), Map.of()))
                .modelSelection(new ModelSelection("OpenAI", "gpt-primary"))
                .providerName("OpenAI")
                .originalPrompt("make it better")
                .requestBodyApiKeys(Map.of("OpenAI", "sk-test"))
                .build();

        StepVerifier.create(service.enhance(command))
                .expectNext("backup enhanced")
                .verifyComplete();

        assertEquals(ProviderTaskFallbackOutcome.BACKUP_SUCCEEDED, recorder.last().getOutcome());
        assertEquals("Anthropic", recorder.last().getBackupProvider());
        assertFalse(recorder.last().getMetadata().toString().contains("sk-test"));
    }

    @Test
    void shouldReturnOriginalPromptWhenPromptEnhanceBackupAlsoFails() {
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        PromptTemplateApplicationService promptTemplateApplicationService = new PromptTemplateApplicationService(
                new InMemoryPromptTemplateRepository(),
                new PromptTemplateRenderer());
        CapturingFallbackRecorder recorder = new CapturingFallbackRecorder();
        EnhancePromptApplicationService service = new EnhancePromptApplicationService(
                llmCallApplicationService,
                promptTemplateApplicationService,
                Mockito.mock(LangChain4jStreamingLlmExecutor.class),
                null,
                fallbackService(recorder));

        when(llmCallApplicationService.resolveBridge(any(), any(), any(), any(), any(), eq(true), eq(ProviderRuntimeUseCase.PROMPT_ENHANCE)))
                .thenReturn(bridge("OpenAI", "gpt-primary"), bridge("Anthropic", "claude-backup"));
        when(llmCallApplicationService.resolveFinalOptions(any(), any(), eq(true)))
                .thenReturn(LlmExecutionOptions.builder().streamOutput(true).build());
        when(llmCallApplicationService.streamPreparedExecution(any(), any()))
                .thenReturn(Flux.error(new IllegalStateException("primary failed")))
                .thenReturn(Flux.error(new IllegalStateException("backup failed")));

        PromptEnhancementCommand command = PromptEnhancementCommand.builder()
                .requestContext(new RequestContext("trace-original", "req-original", null, null, null, Map.of(), Map.of()))
                .modelSelection(new ModelSelection("OpenAI", "gpt-primary"))
                .providerName("OpenAI")
                .originalPrompt("original prompt")
                .build();

        StepVerifier.create(service.enhance(command))
                .expectNext("original prompt")
                .verifyComplete();

        assertEquals(ProviderTaskFallbackOutcome.RETURNED_ORIGINAL_PROMPT, recorder.last().getOutcome());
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
                        .toolCalling(CapabilitySupport.SUPPORTED)
                        .structuredOutput(CapabilitySupport.SUPPORTED)
                        .jsonMode(CapabilitySupport.SUPPORTED)
                        .reasoning(CapabilitySupport.SUPPORTED)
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

    private ProviderTaskFallbackService fallbackService(CapturingFallbackRecorder recorder) {
        ProviderTaskFallbackProperties properties = new ProviderTaskFallbackProperties();
        ProviderTaskFallbackProperties.BackupModel backupModel = new ProviderTaskFallbackProperties.BackupModel();
        backupModel.setProvider("Anthropic");
        backupModel.setModel("claude-backup");
        properties.setUseCases(Map.of(ProviderRuntimeUseCase.PROMPT_ENHANCE.name(), backupModel));
        return new ProviderTaskFallbackService(properties, new DefaultProviderFailureClassifier(), recorder);
    }

    private static class CapturingFallbackRecorder implements ProviderTaskFallbackRecorder {
        private final List<ProviderTaskFallbackRecordCommand> records = new ArrayList<>();

        @Override
        public void record(ProviderTaskFallbackRecordCommand command) {
            records.add(command);
        }

        private ProviderTaskFallbackRecordCommand last() {
            return records.get(records.size() - 1);
        }
    }
}
