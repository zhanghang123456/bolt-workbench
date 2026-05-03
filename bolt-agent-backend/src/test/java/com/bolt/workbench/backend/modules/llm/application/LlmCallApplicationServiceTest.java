package com.bolt.workbench.backend.modules.llm.application;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.ProviderConfigRefDto;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.config.LlmPolicyConfig;
import com.bolt.workbench.backend.contract.dto.response.CommonResponseMetadataDto;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.llm.domain.LlmTextResult;
import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
import com.bolt.workbench.backend.modules.llm.domain.ReasoningModelPolicy;
import com.bolt.workbench.backend.modules.llm.domain.TokenLimitPolicy;
import com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j.LangChain4jLlmExecutor;
import com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j.LangChain4jStreamingLlmExecutor;
import com.bolt.workbench.backend.modules.model.application.ModelCatalogApplicationService;
import com.bolt.workbench.backend.modules.model.application.ModelCatalogQuery;
import com.bolt.workbench.backend.modules.model.application.ProviderApplicationService;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelListResult;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.domain.ProviderCapabilities;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CompositeCredentialResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderRuntimeConfig;
import com.bolt.workbench.backend.modules.model.infrastructure.langchain4j.ProviderModelFactoryRouter;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatcher;
import org.mockito.Mockito;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LlmCallApplicationServiceTest {

    @Test
    void shouldBridgeProviderModelAndCredentialInputs() {
        ModelCatalogApplicationService modelCatalogApplicationService = Mockito.mock(ModelCatalogApplicationService.class);
        ProviderApplicationService providerApplicationService = Mockito.mock(ProviderApplicationService.class);
        CompositeCredentialResolver compositeCredentialResolver = Mockito.mock(CompositeCredentialResolver.class);
        ProviderModelFactoryRouter providerModelFactoryRouter = Mockito.mock(ProviderModelFactoryRouter.class);
        LangChain4jLlmExecutor langChain4jLlmExecutor = Mockito.mock(LangChain4jLlmExecutor.class);
        LangChain4jStreamingLlmExecutor streamingLlmExecutor = Mockito.mock(LangChain4jStreamingLlmExecutor.class);
        LlmCallApplicationService service = new LlmCallApplicationService(
                modelCatalogApplicationService,
                providerApplicationService,
                compositeCredentialResolver,
                providerModelFactoryRouter,
                tokenLimitPolicy(),
                new ReasoningModelPolicy(),
                langChain4jLlmExecutor,
                streamingLlmExecutor);

        RequestContext requestContext = new RequestContext("trace-1", "req-1", null, null, null, Map.of("x", "1"), Map.of("cookie", "v"));
        ModelSelection selection = new ModelSelection("OpenAI", "gpt-4o");
        ProviderRuntimeConfig runtimeConfig = ProviderRuntimeConfig.builder().defaultBaseUrl("https://api.openai.com").build();
        ProviderCredentialContext credentialContext = ProviderCredentialContext.builder().providerName("OpenAI").apiKey("sk-test").build();
        ModelProvider provider = provider("OpenAI", runtimeConfig, new ProviderCapabilities(false, true, true, true, false, true));
        ChatModel chatModel = Mockito.mock(ChatModel.class);

        Mockito.when(providerApplicationService.requireProvider("OpenAI")).thenReturn(provider);
        Mockito.when(modelCatalogApplicationService.getModelsByProvider(Mockito.eq("OpenAI"), Mockito.any(ModelCatalogQuery.class)))
                .thenReturn(new ModelListResult(List.of(new ModelInfo("gpt-4o", "GPT-4o", "OpenAI", 128000, 16384)), List.of(), null));
        Mockito.when(compositeCredentialResolver.resolve(
                        Mockito.eq("OpenAI"),
                        Mockito.same(requestContext),
                        Mockito.argThat(matchesCredentialBody("OpenAI", "gpt-4o", "sk-body", "custom")),
                        Mockito.same(runtimeConfig)))
                .thenReturn(credentialContext);
        Mockito.when(providerModelFactoryRouter.createChatModel(
                        Mockito.argThat(matchesSelection("OpenAI", "gpt-4o")),
                        Mockito.same(credentialContext)))
                .thenReturn(chatModel);

        LlmCallApplicationService.PreparedExecution preparedExecution = service.prepareExecution(LlmExecutionCommand.builder()
                .requestContext(requestContext)
                .modelSelection(selection)
                .providerName("OpenAI")
                .prompt(LlmPrompt.singleUserMessage("system", "message"))
                .options(new LlmExecutionOptions(0.5, 256, null, null, null, false))
                .requestBodyApiKeys(Map.of("OpenAI", "sk-body"))
                .providerConfig(new ProviderConfigRefDto("OpenAI", "custom"))
                .build());

        ArgumentCaptor<ModelCatalogQuery> queryCaptor = ArgumentCaptor.forClass(ModelCatalogQuery.class);
        Mockito.verify(modelCatalogApplicationService).getModelsByProvider(Mockito.eq("OpenAI"), queryCaptor.capture());
        assertSame(requestContext, queryCaptor.getValue().getRequestContext());
        assertEquals(selection, preparedExecution.getBridge().getModelSelection());
        assertSame(runtimeConfig, preparedExecution.getBridge().getRuntimeConfig());
        assertSame(credentialContext, preparedExecution.getBridge().getCredentialContext());
        assertSame(chatModel, preparedExecution.getBridge().getChatModel());
        assertNull(preparedExecution.getBridge().getStreamingChatModel());
        assertEquals(0D, preparedExecution.getOptions().getTemperature());
        assertEquals(256, preparedExecution.getOptions().getMaxTokens());
        assertNull(preparedExecution.getOptions().getMaxCompletionTokens());
        assertTrue(preparedExecution.getOptions().getToolChoiceNone());
        assertFalse(preparedExecution.getOptions().getReasoningModel());
    }

    @Test
    void shouldCreateStreamingChatModelWhenStreamOutputEnabled() {
        ModelCatalogApplicationService modelCatalogApplicationService = Mockito.mock(ModelCatalogApplicationService.class);
        ProviderApplicationService providerApplicationService = Mockito.mock(ProviderApplicationService.class);
        CompositeCredentialResolver compositeCredentialResolver = Mockito.mock(CompositeCredentialResolver.class);
        ProviderModelFactoryRouter providerModelFactoryRouter = Mockito.mock(ProviderModelFactoryRouter.class);
        LangChain4jLlmExecutor langChain4jLlmExecutor = Mockito.mock(LangChain4jLlmExecutor.class);
        LangChain4jStreamingLlmExecutor streamingLlmExecutor = Mockito.mock(LangChain4jStreamingLlmExecutor.class);
        LlmCallApplicationService service = new LlmCallApplicationService(
                modelCatalogApplicationService,
                providerApplicationService,
                compositeCredentialResolver,
                providerModelFactoryRouter,
                tokenLimitPolicy(),
                new ReasoningModelPolicy(),
                langChain4jLlmExecutor,
                streamingLlmExecutor);

        ProviderRuntimeConfig runtimeConfig = ProviderRuntimeConfig.builder().defaultBaseUrl("http://localhost:11434").build();
        ProviderCredentialContext credentialContext = ProviderCredentialContext.builder().providerName("Ollama").baseUrl("http://localhost:11434").build();
        ModelProvider provider = provider("Ollama", runtimeConfig, new ProviderCapabilities(true, true, false, true, true, false));
        StreamingChatModel streamingChatModel = Mockito.mock(StreamingChatModel.class);

        Mockito.when(providerApplicationService.requireProvider("Ollama")).thenReturn(provider);
        Mockito.when(modelCatalogApplicationService.getModelsByProvider(Mockito.eq("Ollama"), Mockito.any(ModelCatalogQuery.class)))
                .thenReturn(new ModelListResult(List.of(new ModelInfo("o1-preview", "O1", "Ollama", 128000, 64000)), List.of(), null));
        Mockito.when(compositeCredentialResolver.resolve(Mockito.eq("Ollama"), Mockito.any(), Mockito.anyMap(), Mockito.same(runtimeConfig)))
                .thenReturn(credentialContext);
        Mockito.when(providerModelFactoryRouter.createStreamingChatModel(
                        Mockito.argThat(matchesSelection("Ollama", "o1-preview")),
                        Mockito.same(credentialContext)))
                .thenReturn(streamingChatModel);

        LlmCallApplicationService.PreparedExecution preparedExecution = service.prepareExecution(LlmExecutionCommand.builder()
                .requestContext(new RequestContext("trace-2", "req-2", null, null, null, Map.of(), Map.of()))
                .modelSelection(new ModelSelection("Ollama", "o1-preview"))
                .options(new LlmExecutionOptions(null, 1024, null, null, null, true))
                .requestBodyApiKeys(Map.of())
                .build());

        assertSame(streamingChatModel, preparedExecution.getBridge().getStreamingChatModel());
        assertNull(preparedExecution.getBridge().getChatModel());
        assertEquals(1D, preparedExecution.getOptions().getTemperature());
        assertNull(preparedExecution.getOptions().getMaxTokens());
        assertEquals(1024, preparedExecution.getOptions().getMaxCompletionTokens());
        assertTrue(preparedExecution.getOptions().getReasoningModel());
        assertTrue(preparedExecution.getOptions().getStreamOutput());
    }

    @Test
    void shouldThrowBizExceptionWhenModelMissingWithoutDynamicFallback() {
        ModelCatalogApplicationService modelCatalogApplicationService = Mockito.mock(ModelCatalogApplicationService.class);
        ProviderApplicationService providerApplicationService = Mockito.mock(ProviderApplicationService.class);
        CompositeCredentialResolver compositeCredentialResolver = Mockito.mock(CompositeCredentialResolver.class);
        ProviderModelFactoryRouter providerModelFactoryRouter = Mockito.mock(ProviderModelFactoryRouter.class);
        LangChain4jLlmExecutor langChain4jLlmExecutor = Mockito.mock(LangChain4jLlmExecutor.class);
        LangChain4jStreamingLlmExecutor streamingLlmExecutor = Mockito.mock(LangChain4jStreamingLlmExecutor.class);
        LlmCallApplicationService service = new LlmCallApplicationService(
                modelCatalogApplicationService,
                providerApplicationService,
                compositeCredentialResolver,
                providerModelFactoryRouter,
                tokenLimitPolicy(),
                new ReasoningModelPolicy(),
                langChain4jLlmExecutor,
                streamingLlmExecutor);

        ModelProvider provider = provider(
                "Anthropic",
                ProviderRuntimeConfig.builder().defaultBaseUrl("https://api.anthropic.com").build(),
                new ProviderCapabilities(false, true, true, true, false, false));
        Mockito.when(providerApplicationService.requireProvider("Anthropic")).thenReturn(provider);
        Mockito.when(modelCatalogApplicationService.getModelsByProvider(Mockito.eq("Anthropic"), Mockito.any(ModelCatalogQuery.class)))
                .thenReturn(new ModelListResult(List.of(new ModelInfo("claude-3-5-sonnet", "Claude", "Anthropic", 200000, 8192)), List.of(), null));

        BizException exception = assertThrows(BizException.class, () -> service.prepareExecution(LlmExecutionCommand.builder()
                .requestContext(new RequestContext("trace-3", "req-3", null, null, null, Map.of(), Map.of()))
                .modelSelection(new ModelSelection("Anthropic", "missing-model"))
                .options(new LlmExecutionOptions(null, null, null, null, null, false))
                .build()));

        assertEquals(ErrorCodes.INVALID_MODEL, exception.getCode());
    }

    @Test
    void shouldExecuteThroughSynchronousExecutor() {
        ModelCatalogApplicationService modelCatalogApplicationService = Mockito.mock(ModelCatalogApplicationService.class);
        ProviderApplicationService providerApplicationService = Mockito.mock(ProviderApplicationService.class);
        CompositeCredentialResolver compositeCredentialResolver = Mockito.mock(CompositeCredentialResolver.class);
        ProviderModelFactoryRouter providerModelFactoryRouter = Mockito.mock(ProviderModelFactoryRouter.class);
        LangChain4jLlmExecutor langChain4jLlmExecutor = Mockito.mock(LangChain4jLlmExecutor.class);
        LangChain4jStreamingLlmExecutor streamingLlmExecutor = Mockito.mock(LangChain4jStreamingLlmExecutor.class);
        LlmCallApplicationService service = new LlmCallApplicationService(
                modelCatalogApplicationService,
                providerApplicationService,
                compositeCredentialResolver,
                providerModelFactoryRouter,
                tokenLimitPolicy(),
                new ReasoningModelPolicy(),
                langChain4jLlmExecutor,
                streamingLlmExecutor);

        RequestContext requestContext = new RequestContext("trace-exec", "req-exec", null, null, null, Map.of(), Map.of());
        ProviderRuntimeConfig runtimeConfig = ProviderRuntimeConfig.builder().defaultBaseUrl("https://api.openai.com").build();
        ProviderCredentialContext credentialContext = ProviderCredentialContext.builder().providerName("OpenAI").apiKey("sk-test").build();
        ModelProvider provider = provider("OpenAI", runtimeConfig, new ProviderCapabilities(false, true, true, true, false, true));
        ChatModel chatModel = Mockito.mock(ChatModel.class);

        Mockito.when(providerApplicationService.requireProvider("OpenAI")).thenReturn(provider);
        Mockito.when(modelCatalogApplicationService.getModelsByProvider(Mockito.eq("OpenAI"), Mockito.any(ModelCatalogQuery.class)))
                .thenReturn(new ModelListResult(List.of(new ModelInfo("gpt-4o", "GPT-4o", "OpenAI", 128000, 16384)), List.of(), null));
        Mockito.when(compositeCredentialResolver.resolve(Mockito.eq("OpenAI"), Mockito.same(requestContext), Mockito.anyMap(), Mockito.same(runtimeConfig)))
                .thenReturn(credentialContext);
        Mockito.when(providerModelFactoryRouter.createChatModel(Mockito.any(), Mockito.same(credentialContext)))
                .thenReturn(chatModel);
        Mockito.when(langChain4jLlmExecutor.execute(Mockito.any()))
                .thenReturn(LlmTextResult.builder()
                        .text("answer")
                        .finishReason("STOP")
                        .usage(new LlmUsage(1, 2, 3))
                        .providerMetadata(Map.of("id", "resp-1"))
                        .build());

        LlmExecutionResult result = service.execute(LlmExecutionCommand.builder()
                .requestContext(requestContext)
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o"))
                .providerName("OpenAI")
                .prompt(LlmPrompt.singleUserMessage("system", "message"))
                .options(new LlmExecutionOptions(null, 256, null, null, null, false))
                .requestBodyApiKeys(Map.of("OpenAI", "sk-body"))
                .build());

        assertEquals("answer", result.getText());
        assertEquals("STOP", result.getFinishReason());
        assertEquals(3, result.getUsage().getTotalTokens());
        assertEquals("resp-1", result.getProviderMetadata().get("id"));
        assertNotNull(result.getMetadata());
        assertEquals(new CommonResponseMetadataDto("trace-exec", "req-exec", Map.of()), result.getMetadata());
        Mockito.verify(langChain4jLlmExecutor).execute(Mockito.any(LlmCallApplicationService.PreparedExecution.class));
    }

    @Test
    void shouldRejectStreamingCommandForSynchronousExecute() {
        LlmCallApplicationService service = new LlmCallApplicationService(
                Mockito.mock(ModelCatalogApplicationService.class),
                Mockito.mock(ProviderApplicationService.class),
                Mockito.mock(CompositeCredentialResolver.class),
                Mockito.mock(ProviderModelFactoryRouter.class),
                tokenLimitPolicy(),
                new ReasoningModelPolicy(),
                Mockito.mock(LangChain4jLlmExecutor.class),
                Mockito.mock(LangChain4jStreamingLlmExecutor.class));

        BizException exception = assertThrows(BizException.class, () -> service.execute(LlmExecutionCommand.builder()
                .requestContext(new RequestContext("trace-stream", "req-stream", null, null, null, Map.of(), Map.of()))
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o"))
                .providerName("OpenAI")
                .prompt(LlmPrompt.singleUserMessage("system", "message"))
                .options(new LlmExecutionOptions(null, 256, null, null, null, true))
                .requestBodyApiKeys(Map.of())
                .build()));

        assertEquals(ErrorCodes.INVALID_REQUEST, exception.getCode());
        assertEquals("streamOutput=true is not supported by synchronous execute()", exception.getMessage());
    }

    @Test
    void shouldExecuteThroughStreamingExecutor() {
        ModelCatalogApplicationService modelCatalogApplicationService = Mockito.mock(ModelCatalogApplicationService.class);
        ProviderApplicationService providerApplicationService = Mockito.mock(ProviderApplicationService.class);
        CompositeCredentialResolver compositeCredentialResolver = Mockito.mock(CompositeCredentialResolver.class);
        ProviderModelFactoryRouter providerModelFactoryRouter = Mockito.mock(ProviderModelFactoryRouter.class);
        LangChain4jLlmExecutor langChain4jLlmExecutor = Mockito.mock(LangChain4jLlmExecutor.class);
        LangChain4jStreamingLlmExecutor streamingLlmExecutor = Mockito.mock(LangChain4jStreamingLlmExecutor.class);
        LlmCallApplicationService service = new LlmCallApplicationService(
                modelCatalogApplicationService,
                providerApplicationService,
                compositeCredentialResolver,
                providerModelFactoryRouter,
                tokenLimitPolicy(),
                new ReasoningModelPolicy(),
                langChain4jLlmExecutor,
                streamingLlmExecutor);

        RequestContext requestContext = new RequestContext("trace-stream", "req-stream", null, null, null, Map.of(), Map.of());
        ProviderRuntimeConfig runtimeConfig = ProviderRuntimeConfig.builder().defaultBaseUrl("https://api.openai.com").build();
        ProviderCredentialContext credentialContext = ProviderCredentialContext.builder().providerName("OpenAI").apiKey("sk-test").build();
        ModelProvider provider = provider("OpenAI", runtimeConfig, new ProviderCapabilities(false, true, true, true, false, true));
        StreamingChatModel streamingChatModel = Mockito.mock(StreamingChatModel.class);

        Mockito.when(providerApplicationService.requireProvider("OpenAI")).thenReturn(provider);
        Mockito.when(modelCatalogApplicationService.getModelsByProvider(Mockito.eq("OpenAI"), Mockito.any(ModelCatalogQuery.class)))
                .thenReturn(new ModelListResult(List.of(new ModelInfo("gpt-4o", "GPT-4o", "OpenAI", 128000, 16384)), List.of(), null));
        Mockito.when(compositeCredentialResolver.resolve(Mockito.eq("OpenAI"), Mockito.same(requestContext), Mockito.anyMap(), Mockito.same(runtimeConfig)))
                .thenReturn(credentialContext);
        Mockito.when(providerModelFactoryRouter.createStreamingChatModel(Mockito.any(), Mockito.same(credentialContext)))
                .thenReturn(streamingChatModel);
        Mockito.when(streamingLlmExecutor.execute(Mockito.any(), Mockito.any())).thenReturn(Flux.just("hel", "lo"));

        Flux<String> result = service.stream(LlmExecutionCommand.builder()
                .requestContext(requestContext)
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o"))
                .providerName("OpenAI")
                .prompt(LlmPrompt.singleUserMessage("system", "message"))
                .options(new LlmExecutionOptions(null, 256, null, null, null, true))
                .requestBodyApiKeys(Map.of("OpenAI", "sk-body"))
                .build());

        assertEquals(List.of("hel", "lo"), result.collectList().block());
        Mockito.verify(streamingLlmExecutor).execute(Mockito.any(LlmCallApplicationService.PreparedExecution.class), Mockito.any());
        Mockito.verifyNoInteractions(langChain4jLlmExecutor);
    }

    @Test
    void shouldForwardCompletionObserverToStreamingExecutor() {
        ModelCatalogApplicationService modelCatalogApplicationService = Mockito.mock(ModelCatalogApplicationService.class);
        ProviderApplicationService providerApplicationService = Mockito.mock(ProviderApplicationService.class);
        CompositeCredentialResolver compositeCredentialResolver = Mockito.mock(CompositeCredentialResolver.class);
        ProviderModelFactoryRouter providerModelFactoryRouter = Mockito.mock(ProviderModelFactoryRouter.class);
        LangChain4jLlmExecutor langChain4jLlmExecutor = Mockito.mock(LangChain4jLlmExecutor.class);
        LangChain4jStreamingLlmExecutor streamingLlmExecutor = Mockito.mock(LangChain4jStreamingLlmExecutor.class);
        LlmCallApplicationService service = new LlmCallApplicationService(
                modelCatalogApplicationService,
                providerApplicationService,
                compositeCredentialResolver,
                providerModelFactoryRouter,
                tokenLimitPolicy(),
                new ReasoningModelPolicy(),
                langChain4jLlmExecutor,
                streamingLlmExecutor);

        RequestContext requestContext = new RequestContext("trace-stream-observer", "req-stream-observer", null, null, null, Map.of(), Map.of());
        ProviderRuntimeConfig runtimeConfig = ProviderRuntimeConfig.builder().defaultBaseUrl("https://api.openai.com").build();
        ProviderCredentialContext credentialContext = ProviderCredentialContext.builder().providerName("OpenAI").apiKey("sk-test").build();
        ModelProvider provider = provider("OpenAI", runtimeConfig, new ProviderCapabilities(false, true, true, true, false, true));
        StreamingChatModel streamingChatModel = Mockito.mock(StreamingChatModel.class);
        AtomicReference<Consumer<LlmTextResult>> observerRef = new AtomicReference<>();

        Mockito.when(providerApplicationService.requireProvider("OpenAI")).thenReturn(provider);
        Mockito.when(modelCatalogApplicationService.getModelsByProvider(Mockito.eq("OpenAI"), Mockito.any(ModelCatalogQuery.class)))
                .thenReturn(new ModelListResult(List.of(new ModelInfo("gpt-4o", "GPT-4o", "OpenAI", 128000, 16384)), List.of(), null));
        Mockito.when(compositeCredentialResolver.resolve(Mockito.eq("OpenAI"), Mockito.same(requestContext), Mockito.anyMap(), Mockito.same(runtimeConfig)))
                .thenReturn(credentialContext);
        Mockito.when(providerModelFactoryRouter.createStreamingChatModel(Mockito.any(), Mockito.same(credentialContext)))
                .thenReturn(streamingChatModel);
        Mockito.when(streamingLlmExecutor.execute(Mockito.any(), Mockito.any()))
                .thenAnswer(invocation -> {
                    observerRef.set(invocation.getArgument(1));
                    return Flux.just("token");
                });

        Flux<String> result = service.stream(
                LlmExecutionCommand.builder()
                        .requestContext(requestContext)
                        .modelSelection(new ModelSelection("OpenAI", "gpt-4o"))
                        .providerName("OpenAI")
                        .prompt(LlmPrompt.singleUserMessage("system", "message"))
                        .options(new LlmExecutionOptions(null, 256, null, null, null, true))
                        .requestBodyApiKeys(Map.of("OpenAI", "sk-body"))
                        .build(),
                completion -> {
                });

        assertEquals(List.of("token"), result.collectList().block());
        assertNotNull(observerRef.get());
        Mockito.verify(streamingLlmExecutor).execute(Mockito.any(LlmCallApplicationService.PreparedExecution.class), Mockito.any());
    }

    @Test
    void shouldRejectNonStreamingCommandForStreamMethod() {
        LlmCallApplicationService service = new LlmCallApplicationService(
                Mockito.mock(ModelCatalogApplicationService.class),
                Mockito.mock(ProviderApplicationService.class),
                Mockito.mock(CompositeCredentialResolver.class),
                Mockito.mock(ProviderModelFactoryRouter.class),
                tokenLimitPolicy(),
                new ReasoningModelPolicy(),
                Mockito.mock(LangChain4jLlmExecutor.class),
                Mockito.mock(LangChain4jStreamingLlmExecutor.class));

        BizException exception = assertThrows(BizException.class, () -> service.stream(LlmExecutionCommand.builder()
                .requestContext(new RequestContext("trace-non-stream", "req-non-stream", null, null, null, Map.of(), Map.of()))
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o"))
                .providerName("OpenAI")
                .prompt(LlmPrompt.singleUserMessage("system", "message"))
                .options(new LlmExecutionOptions(null, 256, null, null, null, false))
                .requestBodyApiKeys(Map.of())
                .build()));

        assertEquals(ErrorCodes.INVALID_REQUEST, exception.getCode());
        assertEquals("streamOutput=true is required by streaming stream()", exception.getMessage());
    }

    private static ArgumentMatcher<ModelSelection> matchesSelection(String provider, String model) {
        return selection -> selection != null
                && provider.equals(selection.getProvider())
                && model.equals(selection.getModel());
    }

    private static ArgumentMatcher<Map<String, Object>> matchesCredentialBody(
            String provider,
            String model,
            String apiKey,
            String providerConfigKey) {
        return body -> body != null
                && provider.equals(body.get("provider"))
                && model.equals(body.get("model"))
                && body.get("apiKeys") instanceof Map<?, ?> apiKeys
                && apiKey.equals(apiKeys.get(provider))
                && body.get("providerConfig") instanceof ProviderConfigRefDto providerConfig
                && provider.equals(providerConfig.getProvider())
                && providerConfigKey.equals(providerConfig.getConfigKey());
    }

    private ModelProvider provider(String name, ProviderRuntimeConfig runtimeConfig, ProviderCapabilities capabilities) {
        ModelProvider provider = Mockito.mock(ModelProvider.class);
        Mockito.when(provider.name()).thenReturn(name);
        Mockito.when(provider.runtimeConfig()).thenReturn(runtimeConfig);
        Mockito.when(provider.capabilities()).thenReturn(capabilities);
        return provider;
    }

    private TokenLimitPolicy tokenLimitPolicy() {
        LlmPolicyConfig config = new LlmPolicyConfig();
        config.setMaxTokens(128000);
        config.setFallbackCompletionTokenCap(16384);
        config.setCompletionLimits(Map.of("OpenAI", 4096, "Ollama", 8192, "Anthropic", 64000));
        return new TokenLimitPolicy(config);
    }
}
