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
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderEndpoint;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import dev.langchain4j.model.chat.StreamingChatModel;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

class EnhancePromptApplicationServiceTest {

    /**
     * 验证 enhancer 会通过共享 bridge 指定 PROMPT_ENHANCEMENT，并保持原有 raw token 输出行为。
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

        when(llmCallApplicationService.resolveBridge(any(), any(), any(), any(), any(), eq(true), eq(ProviderRuntimeUseCase.PROMPT_ENHANCEMENT)))
                .thenReturn(bridge);
        when(llmCallApplicationService.resolveFinalOptions(Mockito.same(bridge.getModelInfo()), any(), eq(true)))
                .thenReturn(resolvedOptions);
        when(streamingExecutor.execute(any())).thenReturn(Flux.just("enhanced", " prompt"));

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
        verify(streamingExecutor).execute(executionCaptor.capture());
        assertEquals(prepared.getSystemPrompt(), executionCaptor.getValue().getPrompt().getSystem());
        assertEquals(prepared.getUserPrompt(), executionCaptor.getValue().getPrompt().getMessages().get(0).getContent());
    }
}
