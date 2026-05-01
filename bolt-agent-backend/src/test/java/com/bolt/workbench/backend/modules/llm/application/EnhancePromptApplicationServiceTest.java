package com.bolt.workbench.backend.modules.llm.application;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.config.LlmPolicyConfig;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.ReasoningModelPolicy;
import com.bolt.workbench.backend.modules.llm.domain.TokenLimitPolicy;
import com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j.LangChain4jLlmExecutor;
import com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j.LangChain4jStreamingLlmExecutor;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.InMemoryPromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptTemplateRenderer;
import com.bolt.workbench.backend.modules.model.application.ModelCatalogApplicationService;
import com.bolt.workbench.backend.modules.model.application.ProviderApplicationService;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.domain.ProviderCapabilities;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CompositeCredentialResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderRuntimeConfig;
import com.bolt.workbench.backend.modules.model.infrastructure.langchain4j.ProviderModelFactoryRouter;
import dev.langchain4j.model.chat.StreamingChatModel;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EnhancePromptApplicationServiceTest {

    /**
     * 验证增强链路会渲染 T04 模板，并把结果组装成 PreparedExecution 交给流式 executor。
     */
    @Test
    void shouldRenderEnhancerTemplatesAndDelegateToStreamingExecutor() {
        ModelCatalogApplicationService modelCatalogApplicationService = Mockito.mock(ModelCatalogApplicationService.class);
        ProviderApplicationService providerApplicationService = Mockito.mock(ProviderApplicationService.class);
        CompositeCredentialResolver compositeCredentialResolver = Mockito.mock(CompositeCredentialResolver.class);
        ProviderModelFactoryRouter providerModelFactoryRouter = Mockito.mock(ProviderModelFactoryRouter.class);
        LangChain4jLlmExecutor langChain4jLlmExecutor = Mockito.mock(LangChain4jLlmExecutor.class);
        LangChain4jStreamingLlmExecutor streamingExecutor = Mockito.mock(LangChain4jStreamingLlmExecutor.class);
        LlmCallApplicationService llmCallApplicationService = new LlmCallApplicationService(
                modelCatalogApplicationService,
                providerApplicationService,
                compositeCredentialResolver,
                providerModelFactoryRouter,
                tokenLimitPolicy(),
                new ReasoningModelPolicy(),
                langChain4jLlmExecutor);
        PromptTemplateApplicationService promptTemplateApplicationService = new PromptTemplateApplicationService(
                new InMemoryPromptTemplateRepository(),
                new PromptTemplateRenderer());
        EnhancePromptApplicationService service = new EnhancePromptApplicationService(
                llmCallApplicationService,
                promptTemplateApplicationService,
                streamingExecutor);

        ProviderRuntimeConfig runtimeConfig = ProviderRuntimeConfig.builder().defaultBaseUrl("https://api.openai.com").build();
        ProviderCredentialContext credentialContext = ProviderCredentialContext.builder().providerName("OpenAI").apiKey("sk-test").build();
        ModelProvider provider = Mockito.mock(ModelProvider.class);
        StreamingChatModel streamingChatModel = Mockito.mock(StreamingChatModel.class);

        Mockito.when(provider.name()).thenReturn("OpenAI");
        Mockito.when(provider.runtimeConfig()).thenReturn(runtimeConfig);
        Mockito.when(provider.capabilities()).thenReturn(new ProviderCapabilities(false, true, true, true, false, true));
        Mockito.when(providerApplicationService.requireProvider("OpenAI")).thenReturn(provider);
        Mockito.when(modelCatalogApplicationService.getModelsByProvider(Mockito.eq("OpenAI"), Mockito.any()))
                .thenReturn(new com.bolt.workbench.backend.modules.model.domain.ModelListResult(
                        List.of(new com.bolt.workbench.backend.modules.model.domain.ModelInfo("gpt-4.1", "GPT-4.1", "OpenAI", 128000, 16384)),
                        List.of(),
                        null));
        Mockito.when(compositeCredentialResolver.resolve(Mockito.eq("OpenAI"), Mockito.any(), Mockito.anyMap(), Mockito.same(runtimeConfig)))
                .thenReturn(credentialContext);
        Mockito.when(providerModelFactoryRouter.createStreamingChatModel(Mockito.any(), Mockito.same(credentialContext)))
                .thenReturn(streamingChatModel);
        Mockito.when(streamingExecutor.execute(Mockito.any())).thenReturn(Flux.just("enhanced", " prompt"));

        PromptEnhancementCommand command = PromptEnhancementCommand.builder()
                .requestContext(new RequestContext("trace-4", "req-4", null, null, null, Map.of(), Map.of()))
                .modelSelection(new ModelSelection("OpenAI", "gpt-4.1"))
                .originalPrompt("polish this prompt")
                .options(new LlmExecutionOptions(null, null, null, null, null, false))
                .requestBodyApiKeys(Map.of("OpenAI", "sk-test"))
                .build();

        EnhancePromptApplicationService.PreparedPromptEnhancement prepared = service.prepareEnhancement(command);

        assertEquals("polish this prompt", prepared.getOriginalPrompt());
        assertSame(streamingChatModel, prepared.getBridge().getStreamingChatModel());
        assertEquals(0D, prepared.getOptions().getTemperature());
        assertEquals(16384, prepared.getOptions().getMaxTokens());
        assertFalse(prepared.getOptions().getReasoningModel());
        assertTrue(prepared.getOptions().getStreamOutput());
        assertTrue(prepared.getSystemPrompt().contains("ONLY contain the enhanced prompt text"));
        assertTrue(prepared.getUserPrompt().contains("[Model: gpt-4.1]"));
        assertTrue(prepared.getUserPrompt().contains("[Provider: OpenAI]"));
        assertTrue(prepared.getUserPrompt().contains("<original_prompt>"));
        assertTrue(prepared.getUserPrompt().contains("polish this prompt"));
        assertEquals(prepared.getSystemPrompt(), prepared.getPreparedExecution().getPrompt().getSystem());
        assertEquals(prepared.getUserPrompt(), prepared.getPreparedExecution().getPrompt().getMessages().get(0).getContent());

        StepVerifier.create(service.enhance(command))
                .expectNext("enhanced", " prompt")
                .verifyComplete();

        ArgumentCaptor<LlmCallApplicationService.PreparedExecution> executionCaptor =
                ArgumentCaptor.forClass(LlmCallApplicationService.PreparedExecution.class);
        Mockito.verify(streamingExecutor).execute(executionCaptor.capture());
        assertEquals(prepared.getSystemPrompt(), executionCaptor.getValue().getPrompt().getSystem());
        assertEquals(prepared.getUserPrompt(), executionCaptor.getValue().getPrompt().getMessages().get(0).getContent());
    }

    /**
     * 验证 provider 不支持 streaming 时仍在 prepare 阶段直接失败。
     */
    @Test
    void shouldThrowBizExceptionWhenEnhancementProviderDoesNotSupportStreaming() {
        ModelCatalogApplicationService modelCatalogApplicationService = Mockito.mock(ModelCatalogApplicationService.class);
        ProviderApplicationService providerApplicationService = Mockito.mock(ProviderApplicationService.class);
        CompositeCredentialResolver compositeCredentialResolver = Mockito.mock(CompositeCredentialResolver.class);
        ProviderModelFactoryRouter providerModelFactoryRouter = Mockito.mock(ProviderModelFactoryRouter.class);
        LangChain4jLlmExecutor langChain4jLlmExecutor = Mockito.mock(LangChain4jLlmExecutor.class);
        LangChain4jStreamingLlmExecutor streamingExecutor = Mockito.mock(LangChain4jStreamingLlmExecutor.class);
        LlmCallApplicationService llmCallApplicationService = new LlmCallApplicationService(
                modelCatalogApplicationService,
                providerApplicationService,
                compositeCredentialResolver,
                providerModelFactoryRouter,
                tokenLimitPolicy(),
                new ReasoningModelPolicy(),
                langChain4jLlmExecutor);
        PromptTemplateApplicationService promptTemplateApplicationService = new PromptTemplateApplicationService(
                new InMemoryPromptTemplateRepository(),
                new PromptTemplateRenderer());
        EnhancePromptApplicationService service = new EnhancePromptApplicationService(
                llmCallApplicationService,
                promptTemplateApplicationService,
                streamingExecutor);

        ModelProvider provider = Mockito.mock(ModelProvider.class);
        Mockito.when(provider.name()).thenReturn("CustomProvider");
        Mockito.when(provider.runtimeConfig()).thenReturn(ProviderRuntimeConfig.builder().build());
        Mockito.when(provider.capabilities()).thenReturn(new ProviderCapabilities(false, false, true, true, false, false));
        Mockito.when(providerApplicationService.requireProvider("CustomProvider")).thenReturn(provider);
        Mockito.when(modelCatalogApplicationService.getModelsByProvider(Mockito.eq("CustomProvider"), Mockito.any()))
                .thenReturn(new com.bolt.workbench.backend.modules.model.domain.ModelListResult(
                        List.of(new com.bolt.workbench.backend.modules.model.domain.ModelInfo("custom-chat", "Custom Chat", "CustomProvider", 8192, 4096)),
                        List.of(),
                        null));

        BizException exception = assertThrows(BizException.class, () -> service.prepareEnhancement(PromptEnhancementCommand.builder()
                .requestContext(new RequestContext("trace-5", "req-5", null, null, null, Map.of(), Map.of()))
                .modelSelection(new ModelSelection("CustomProvider", "custom-chat"))
                .originalPrompt("rewrite")
                .options(new LlmExecutionOptions(null, null, null, null, null, false))
                .build()));

        assertEquals(ErrorCodes.INVALID_PROVIDER, exception.getCode());
    }

    private TokenLimitPolicy tokenLimitPolicy() {
        LlmPolicyConfig config = new LlmPolicyConfig();
        config.setMaxTokens(128000);
        config.setFallbackCompletionTokenCap(16384);
        config.setCompletionLimits(Map.of("OpenAI", 4096, "CustomProvider", 4096));
        return new TokenLimitPolicy(config);
    }
}
