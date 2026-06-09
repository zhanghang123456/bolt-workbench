package com.bolt.workbench.backend.modules.llm.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
import com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent;
import com.bolt.workbench.backend.modules.llm.domain.ReasoningModelPolicy;
import com.bolt.workbench.backend.modules.llm.domain.TokenLimitPolicy;
import com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j.LangChain4jLlmExecutor;
import com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j.LangChain4jStreamingLlmExecutor;
import com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j.NativeToolCallEvent;
import com.bolt.workbench.backend.modules.model.application.ModelCatalogApplicationService;
import com.bolt.workbench.backend.modules.model.application.ModelCatalogQuery;
import com.bolt.workbench.backend.modules.model.application.invocation.ProviderInvocationAttempt;
import com.bolt.workbench.backend.modules.model.application.invocation.ProviderInvocationRecordCommand;
import com.bolt.workbench.backend.modules.model.application.invocation.ProviderInvocationRecorder;
import com.bolt.workbench.backend.modules.model.application.invocation.ProviderInvocationUsage;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionResult;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionService;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelListResult;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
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
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderResolutionTrace;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import com.bolt.workbench.backend.modules.model.infrastructure.langchain4j.LangChain4jModelFactory;
import com.bolt.workbench.backend.modules.model.infrastructure.langchain4j.LangChain4jStreamingModelFactory;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

class LlmCallApplicationServiceTest {

    /**
     * 验证 llmcall 会通过 config-only runtime resolver 进入模型工厂，并保留解析后的 endpoint 事实。
     */
    @Test
    void shouldResolveLegacyRuntimeProfileForLlmCall() {
        ModelCatalogApplicationService modelCatalogApplicationService = Mockito.mock(ModelCatalogApplicationService.class);
        ProviderRuntimeResolutionService runtimeResolutionService = Mockito.mock(ProviderRuntimeResolutionService.class);
        LangChain4jModelFactory modelFactory = Mockito.mock(LangChain4jModelFactory.class);
        LangChain4jStreamingModelFactory streamingModelFactory = Mockito.mock(LangChain4jStreamingModelFactory.class);
        LangChain4jLlmExecutor langChain4jLlmExecutor = Mockito.mock(LangChain4jLlmExecutor.class);
        LangChain4jStreamingLlmExecutor streamingLlmExecutor = Mockito.mock(LangChain4jStreamingLlmExecutor.class);
        LlmCallApplicationService service = new LlmCallApplicationService(
                modelCatalogApplicationService,
                runtimeResolutionService,
                modelFactory,
                streamingModelFactory,
                tokenLimitPolicy(),
                new ReasoningModelPolicy(),
                langChain4jLlmExecutor,
                streamingLlmExecutor);

        RequestContext requestContext = new RequestContext("trace-1", "req-1", null, null, null, Map.of(), Map.of());
        ProviderRuntimeProfile runtimeProfile = runtimeProfile("OpenAI", "gpt-4o", "https://legacy.example.com/v1", true);
        ChatModel chatModel = Mockito.mock(ChatModel.class);

        when(runtimeResolutionService.resolve(any())).thenReturn(ProviderRuntimeResolutionResult.builder()
                .runtimeProfile(runtimeProfile)
                .build());
        when(modelCatalogApplicationService.getModelsByProvider(Mockito.eq("OpenAI"), Mockito.any(ModelCatalogQuery.class)))
                .thenReturn(new ModelListResult(List.of(new ModelInfo("gpt-4o", "GPT-4o", "OpenAI", 128000, 16384)), List.of(), null));
        when(modelFactory.createChatModel(Mockito.same(runtimeProfile))).thenReturn(chatModel);

        LlmCallApplicationService.PreparedExecution preparedExecution = service.prepareExecution(LlmExecutionCommand.builder()
                .requestContext(requestContext)
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o"))
                .providerName("OpenAI")
                .prompt(LlmPrompt.singleUserMessage("system", "message"))
                .options(LlmExecutionOptions.builder().temperature(0.5).maxTokens(256).streamOutput(false).build())
                .requestBodyApiKeys(Map.of("OpenAI", "sk-body"))
                .providerConfig(new ProviderConfigRefDto("OpenAI", "custom"))
                .build());

        ArgumentCaptor<com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionCommand> commandCaptor =
                ArgumentCaptor.forClass(com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionCommand.class);
        verify(runtimeResolutionService).resolve(commandCaptor.capture());
        assertEquals(ProviderRuntimeUseCase.LLM_CALL, commandCaptor.getValue().getUseCase());
        assertEquals("OpenAI", commandCaptor.getValue().getModelSelection().getProvider());
        assertEquals("gpt-4o", commandCaptor.getValue().getModelSelection().getModel());
        assertSame(runtimeProfile, preparedExecution.getBridge().getRuntimeProfile());
        assertSame(chatModel, preparedExecution.getBridge().getChatModel());
        assertEquals("https://legacy.example.com/v1", preparedExecution.getBridge().getRuntimeProfile().getEndpoint().getBaseUrl());
    }

    /**
     * 验证工厂目录未命中时，会回退到 runtime capability 继续计算 token limit，避免动态模型被阻断。
     */
    @Test
    void shouldFallbackToRuntimeCapabilityWhenCatalogMissesModel() {
        ModelCatalogApplicationService modelCatalogApplicationService = Mockito.mock(ModelCatalogApplicationService.class);
        ProviderRuntimeResolutionService runtimeResolutionService = Mockito.mock(ProviderRuntimeResolutionService.class);
        LangChain4jModelFactory modelFactory = Mockito.mock(LangChain4jModelFactory.class);
        LangChain4jStreamingModelFactory streamingModelFactory = Mockito.mock(LangChain4jStreamingModelFactory.class);
        LangChain4jLlmExecutor langChain4jLlmExecutor = Mockito.mock(LangChain4jLlmExecutor.class);
        LlmCallApplicationService service = new LlmCallApplicationService(
                modelCatalogApplicationService,
                runtimeResolutionService,
                modelFactory,
                streamingModelFactory,
                tokenLimitPolicy(),
                new ReasoningModelPolicy(),
                langChain4jLlmExecutor);
        ProviderRuntimeProfile runtimeProfile = runtimeProfile("OpenAI", "dynamic-model", "https://dynamic.example.com/v1", false);

        when(runtimeResolutionService.resolve(any())).thenReturn(ProviderRuntimeResolutionResult.builder()
                .runtimeProfile(runtimeProfile)
                .build());
        when(modelCatalogApplicationService.getModelsByProvider(Mockito.eq("OpenAI"), Mockito.any(ModelCatalogQuery.class)))
                .thenReturn(new ModelListResult(List.of(), List.of(), null));
        when(modelFactory.createChatModel(Mockito.same(runtimeProfile))).thenReturn(Mockito.mock(ChatModel.class));

        LlmCallApplicationService.PreparedExecution preparedExecution = service.prepareExecution(LlmExecutionCommand.builder()
                .requestContext(new RequestContext("trace-2", "req-2", null, null, null, Map.of(), Map.of()))
                .modelSelection(new ModelSelection("OpenAI", "dynamic-model"))
                .providerName("OpenAI")
                .prompt(LlmPrompt.singleUserMessage("system", "message"))
                .options(LlmExecutionOptions.builder().streamOutput(false).build())
                .build());

        assertEquals("dynamic-model", preparedExecution.getBridge().getModelInfo().getName());
        assertEquals(128000, preparedExecution.getBridge().getModelInfo().getMaxTokenAllowed());
        assertEquals(16384, preparedExecution.getBridge().getModelInfo().getMaxCompletionTokens());
    }

    /**
     * 验证同步执行结果仍保持 legacy 响应元数据结构，同时底层改为走 runtime profile。
     */
    @Test
    void shouldExecuteThroughSynchronousExecutor() {
        ModelCatalogApplicationService modelCatalogApplicationService = Mockito.mock(ModelCatalogApplicationService.class);
        ProviderRuntimeResolutionService runtimeResolutionService = Mockito.mock(ProviderRuntimeResolutionService.class);
        LangChain4jModelFactory modelFactory = Mockito.mock(LangChain4jModelFactory.class);
        LangChain4jStreamingModelFactory streamingModelFactory = Mockito.mock(LangChain4jStreamingModelFactory.class);
        LangChain4jLlmExecutor langChain4jLlmExecutor = Mockito.mock(LangChain4jLlmExecutor.class);
        LlmCallApplicationService service = new LlmCallApplicationService(
                modelCatalogApplicationService,
                runtimeResolutionService,
                modelFactory,
                streamingModelFactory,
                tokenLimitPolicy(),
                new ReasoningModelPolicy(),
                langChain4jLlmExecutor);
        RequestContext requestContext = new RequestContext("trace-exec", "req-exec", null, null, null, Map.of(), Map.of());
        ProviderRuntimeProfile runtimeProfile = runtimeProfile("OpenAI", "gpt-4o", "https://legacy.example.com/v1", true);

        when(runtimeResolutionService.resolve(any())).thenReturn(ProviderRuntimeResolutionResult.builder()
                .runtimeProfile(runtimeProfile)
                .build());
        when(modelCatalogApplicationService.getModelsByProvider(Mockito.eq("OpenAI"), Mockito.any(ModelCatalogQuery.class)))
                .thenReturn(new ModelListResult(List.of(new ModelInfo("gpt-4o", "GPT-4o", "OpenAI", 128000, 16384)), List.of(), null));
        when(modelFactory.createChatModel(Mockito.same(runtimeProfile))).thenReturn(Mockito.mock(ChatModel.class));
        when(langChain4jLlmExecutor.execute(any())).thenReturn(LlmTextResult.builder()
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
                .options(LlmExecutionOptions.builder().maxTokens(256).streamOutput(false).build())
                .requestBodyApiKeys(Map.of("OpenAI", "sk-body"))
                .build());

        assertEquals("answer", result.getText());
        assertEquals("STOP", result.getFinishReason());
        assertEquals(3, result.getUsage().getTotalTokens());
        assertEquals("resp-1", result.getProviderMetadata().get("id"));
        assertEquals(new CommonResponseMetadataDto("trace-exec", "req-exec", Map.of()), result.getMetadata());
        verify(langChain4jLlmExecutor).execute(any(LlmCallApplicationService.PreparedExecution.class));
    }

    /**
     * 验证同步 Provider 调用成功后会记录 completed invocation，并把 usage 安全传给审计层。
     */
    @Test
    void shouldAuditSuccessfulSynchronousInvocation() {
        ModelCatalogApplicationService modelCatalogApplicationService = Mockito.mock(ModelCatalogApplicationService.class);
        ProviderRuntimeResolutionService runtimeResolutionService = Mockito.mock(ProviderRuntimeResolutionService.class);
        LangChain4jModelFactory modelFactory = Mockito.mock(LangChain4jModelFactory.class);
        LangChain4jStreamingModelFactory streamingModelFactory = Mockito.mock(LangChain4jStreamingModelFactory.class);
        LangChain4jLlmExecutor langChain4jLlmExecutor = Mockito.mock(LangChain4jLlmExecutor.class);
        ProviderInvocationRecorder invocationRecorder = Mockito.mock(ProviderInvocationRecorder.class);
        ProviderInvocationAttempt attempt = ProviderInvocationAttempt.builder().provider("OpenAI").model("gpt-4o").build();
        LlmCallApplicationService service = new LlmCallApplicationService(
                modelCatalogApplicationService,
                runtimeResolutionService,
                modelFactory,
                streamingModelFactory,
                tokenLimitPolicy(),
                new ReasoningModelPolicy(),
                langChain4jLlmExecutor,
                null,
                invocationRecorder);
        ProviderRuntimeProfile runtimeProfile = runtimeProfile("OpenAI", "gpt-4o", "https://legacy.example.com/v1", true);
        when(invocationRecorder.begin(any())).thenReturn(attempt);
        when(runtimeResolutionService.resolve(any())).thenReturn(ProviderRuntimeResolutionResult.builder()
                .runtimeProfile(runtimeProfile)
                .build());
        when(modelCatalogApplicationService.getModelsByProvider(Mockito.eq("OpenAI"), Mockito.any(ModelCatalogQuery.class)))
                .thenReturn(new ModelListResult(List.of(new ModelInfo("gpt-4o", "GPT-4o", "OpenAI", 128000, 16384)), List.of(), null));
        when(modelFactory.createChatModel(Mockito.same(runtimeProfile))).thenReturn(Mockito.mock(ChatModel.class));
        when(langChain4jLlmExecutor.execute(any())).thenReturn(LlmTextResult.builder()
                .text("answer")
                .usage(new LlmUsage(1, 2, 3))
                .providerMetadata(Map.of("id", "resp-1"))
                .build());

        service.execute(LlmExecutionCommand.builder()
                .requestContext(new RequestContext("trace-audit", "req-audit", null, null, "conversation-audit", Map.of(), Map.of()))
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o"))
                .providerName("OpenAI")
                .prompt(LlmPrompt.singleUserMessage("system", "message"))
                .options(LlmExecutionOptions.builder().maxTokens(256).streamOutput(false).build())
                .build());

        ArgumentCaptor<ProviderInvocationRecordCommand> commandCaptor = ArgumentCaptor.forClass(ProviderInvocationRecordCommand.class);
        verify(invocationRecorder, Mockito.atLeastOnce()).begin(commandCaptor.capture());
        assertEquals(ProviderRuntimeUseCase.LLM_CALL, commandCaptor.getAllValues().getLast().getUseCase());
        assertEquals("OpenAI", commandCaptor.getAllValues().getLast().getProvider());
        assertEquals("gpt-4o", commandCaptor.getAllValues().getLast().getModel());
        ArgumentCaptor<ProviderInvocationUsage> usageCaptor = ArgumentCaptor.forClass(ProviderInvocationUsage.class);
        verify(invocationRecorder).recordSuccess(Mockito.same(attempt), usageCaptor.capture(), Mockito.eq(Map.of("id", "resp-1")));
        assertEquals(3, usageCaptor.getValue().getTotalTokens());
    }

    /**
     * 验证 Provider 调用失败时记录 failed invocation，且原异常继续抛给既有错误映射。
     */
    @Test
    void shouldAuditFailedSynchronousInvocationWithoutSwallowingError() {
        ModelCatalogApplicationService modelCatalogApplicationService = Mockito.mock(ModelCatalogApplicationService.class);
        ProviderRuntimeResolutionService runtimeResolutionService = Mockito.mock(ProviderRuntimeResolutionService.class);
        LangChain4jModelFactory modelFactory = Mockito.mock(LangChain4jModelFactory.class);
        LangChain4jStreamingModelFactory streamingModelFactory = Mockito.mock(LangChain4jStreamingModelFactory.class);
        LangChain4jLlmExecutor langChain4jLlmExecutor = Mockito.mock(LangChain4jLlmExecutor.class);
        ProviderInvocationRecorder invocationRecorder = Mockito.mock(ProviderInvocationRecorder.class);
        ProviderInvocationAttempt attempt = ProviderInvocationAttempt.builder().provider("OpenAI").model("gpt-4o").build();
        RuntimeException providerError = new RuntimeException("HTTP 503");
        LlmCallApplicationService service = new LlmCallApplicationService(
                modelCatalogApplicationService,
                runtimeResolutionService,
                modelFactory,
                streamingModelFactory,
                tokenLimitPolicy(),
                new ReasoningModelPolicy(),
                langChain4jLlmExecutor,
                null,
                invocationRecorder);
        ProviderRuntimeProfile runtimeProfile = runtimeProfile("OpenAI", "gpt-4o", "https://legacy.example.com/v1", true);
        when(invocationRecorder.begin(any())).thenReturn(attempt);
        when(runtimeResolutionService.resolve(any())).thenReturn(ProviderRuntimeResolutionResult.builder()
                .runtimeProfile(runtimeProfile)
                .build());
        when(modelCatalogApplicationService.getModelsByProvider(Mockito.eq("OpenAI"), Mockito.any(ModelCatalogQuery.class)))
                .thenReturn(new ModelListResult(List.of(new ModelInfo("gpt-4o", "GPT-4o", "OpenAI", 128000, 16384)), List.of(), null));
        when(modelFactory.createChatModel(Mockito.same(runtimeProfile))).thenReturn(Mockito.mock(ChatModel.class));
        when(langChain4jLlmExecutor.execute(any())).thenThrow(providerError);

        RuntimeException thrown = assertThrows(RuntimeException.class, () -> service.execute(LlmExecutionCommand.builder()
                .requestContext(new RequestContext("trace-fail", "req-fail", null, null, null, Map.of(), Map.of()))
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o"))
                .providerName("OpenAI")
                .prompt(LlmPrompt.singleUserMessage("system", "message"))
                .options(LlmExecutionOptions.builder().maxTokens(256).streamOutput(false).build())
                .build()));

        assertSame(providerError, thrown);
        verify(invocationRecorder).recordFailure(Mockito.same(attempt), Mockito.same(providerError));
    }

    /**
     * 验证 completion observer 仍可透传，且流式链路会把 use case 保持为 llmcall。
     */
    @Test
    void shouldForwardCompletionObserverToStreamingExecutor() {
        ModelCatalogApplicationService modelCatalogApplicationService = Mockito.mock(ModelCatalogApplicationService.class);
        ProviderRuntimeResolutionService runtimeResolutionService = Mockito.mock(ProviderRuntimeResolutionService.class);
        LangChain4jModelFactory modelFactory = Mockito.mock(LangChain4jModelFactory.class);
        LangChain4jStreamingModelFactory streamingModelFactory = Mockito.mock(LangChain4jStreamingModelFactory.class);
        LangChain4jLlmExecutor langChain4jLlmExecutor = Mockito.mock(LangChain4jLlmExecutor.class);
        LangChain4jStreamingLlmExecutor streamingLlmExecutor = Mockito.mock(LangChain4jStreamingLlmExecutor.class);
        LlmCallApplicationService service = new LlmCallApplicationService(
                modelCatalogApplicationService,
                runtimeResolutionService,
                modelFactory,
                streamingModelFactory,
                tokenLimitPolicy(),
                new ReasoningModelPolicy(),
                langChain4jLlmExecutor,
                streamingLlmExecutor);
        ProviderRuntimeProfile runtimeProfile = runtimeProfile("OpenAI", "gpt-4o", "https://legacy.example.com/v1", true);
        AtomicReference<Consumer<LlmTextResult>> observerRef = new AtomicReference<>();

        when(runtimeResolutionService.resolve(any())).thenReturn(ProviderRuntimeResolutionResult.builder()
                .runtimeProfile(runtimeProfile)
                .build());
        when(modelCatalogApplicationService.getModelsByProvider(Mockito.eq("OpenAI"), Mockito.any(ModelCatalogQuery.class)))
                .thenReturn(new ModelListResult(List.of(new ModelInfo("gpt-4o", "GPT-4o", "OpenAI", 128000, 16384)), List.of(), null));
        when(streamingModelFactory.createStreamingChatModel(Mockito.same(runtimeProfile)))
                .thenReturn(Mockito.mock(StreamingChatModel.class));
        when(streamingLlmExecutor.execute(any(), any(), any())).thenAnswer(invocation -> {
            observerRef.set(invocation.getArgument(1));
            return Flux.just("token");
        });

        Flux<String> result = service.stream(
                LlmExecutionCommand.builder()
                        .requestContext(new RequestContext("trace-stream", "req-stream", null, null, null, Map.of(), Map.of()))
                        .modelSelection(new ModelSelection("OpenAI", "gpt-4o"))
                        .providerName("OpenAI")
                        .prompt(LlmPrompt.singleUserMessage("system", "message"))
                        .options(LlmExecutionOptions.builder().maxTokens(256).streamOutput(true).build())
                        .requestBodyApiKeys(Map.of("OpenAI", "sk-body"))
                        .build(),
                completion -> {
                });

        assertEquals(List.of("token"), result.collectList().block());
        assertNotNull(observerRef.get());
        ArgumentCaptor<com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionCommand> commandCaptor =
                ArgumentCaptor.forClass(com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionCommand.class);
        verify(runtimeResolutionService).resolve(commandCaptor.capture());
        assertEquals(ProviderRuntimeUseCase.LLM_CALL, commandCaptor.getValue().getUseCase());
        assertTrue(commandCaptor.getValue().getCapabilityRequirement().isRequiresStreaming());
    }

    /**
     * chat stream 复用同一 bridge 时必须改用 CHAT_STREAM，并且只把 streaming 设为硬要求。
     */
    @Test
    void shouldPrepareChatStreamWithStreamingCapabilityOnly() {
        ModelCatalogApplicationService modelCatalogApplicationService = Mockito.mock(ModelCatalogApplicationService.class);
        ProviderRuntimeResolutionService runtimeResolutionService = Mockito.mock(ProviderRuntimeResolutionService.class);
        LangChain4jModelFactory modelFactory = Mockito.mock(LangChain4jModelFactory.class);
        LangChain4jStreamingModelFactory streamingModelFactory = Mockito.mock(LangChain4jStreamingModelFactory.class);
        LlmCallApplicationService service = new LlmCallApplicationService(
                modelCatalogApplicationService,
                runtimeResolutionService,
                modelFactory,
                streamingModelFactory,
                tokenLimitPolicy(),
                new ReasoningModelPolicy(),
                Mockito.mock(LangChain4jLlmExecutor.class),
                Mockito.mock(LangChain4jStreamingLlmExecutor.class));
        ProviderRuntimeProfile runtimeProfile = runtimeProfile("OpenAI", "gpt-4o", "https://legacy.example.com/v1", true);

        when(runtimeResolutionService.resolve(any())).thenReturn(ProviderRuntimeResolutionResult.builder()
                .runtimeProfile(runtimeProfile)
                .build());
        when(modelCatalogApplicationService.getModelsByProvider(Mockito.eq("OpenAI"), Mockito.any(ModelCatalogQuery.class)))
                .thenReturn(new ModelListResult(List.of(new ModelInfo("gpt-4o", "GPT-4o", "OpenAI", 128000, 16384)), List.of(), null));
        when(streamingModelFactory.createStreamingChatModel(Mockito.same(runtimeProfile)))
                .thenReturn(Mockito.mock(StreamingChatModel.class));

        service.prepareExecution(
                LlmExecutionCommand.builder()
                        .requestContext(new RequestContext("trace-chat", "req-chat", null, null, null, Map.of(), Map.of()))
                        .modelSelection(new ModelSelection("OpenAI", "gpt-4o"))
                        .providerName("OpenAI")
                        .prompt(LlmPrompt.singleUserMessage("system", "message"))
                        .options(LlmExecutionOptions.builder().maxTokens(256).streamOutput(true).build())
                        .requestBodyApiKeys(Map.of("OpenAI", "sk-body"))
                        .build(),
                ProviderRuntimeUseCase.CHAT_STREAM);

        ArgumentCaptor<com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionCommand> commandCaptor =
                ArgumentCaptor.forClass(com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionCommand.class);
        verify(runtimeResolutionService).resolve(commandCaptor.capture());
        assertEquals(ProviderRuntimeUseCase.CHAT_STREAM, commandCaptor.getValue().getUseCase());
        assertTrue(commandCaptor.getValue().getCapabilityRequirement().isRequiresStreaming());
        assertFalse(commandCaptor.getValue().getCapabilityRequirement().isRequiresToolCalling());
    }

    /**
     * 低风险 llmcall 链路缺 model 时应进入 runtime resolver，由 profile.defaultModel 兜底。
     */
    @Test
    void shouldAllowLlmCallMissingModelAndUseRuntimeDefaultModel() {
        ModelCatalogApplicationService modelCatalogApplicationService = Mockito.mock(ModelCatalogApplicationService.class);
        ProviderRuntimeResolutionService runtimeResolutionService = Mockito.mock(ProviderRuntimeResolutionService.class);
        LangChain4jModelFactory modelFactory = Mockito.mock(LangChain4jModelFactory.class);
        LangChain4jStreamingModelFactory streamingModelFactory = Mockito.mock(LangChain4jStreamingModelFactory.class);
        LlmCallApplicationService service = new LlmCallApplicationService(
                modelCatalogApplicationService,
                runtimeResolutionService,
                modelFactory,
                streamingModelFactory,
                tokenLimitPolicy(),
                new ReasoningModelPolicy(),
                Mockito.mock(LangChain4jLlmExecutor.class));
        ProviderRuntimeProfile runtimeProfile = runtimeProfile("OpenAI", "gpt-4.1-mini", "https://profile.example.com/v1", false);

        when(runtimeResolutionService.resolve(any())).thenReturn(ProviderRuntimeResolutionResult.builder()
                .runtimeProfile(runtimeProfile)
                .build());
        when(modelCatalogApplicationService.getModelsByProvider(Mockito.eq("OpenAI"), Mockito.any(ModelCatalogQuery.class)))
                .thenReturn(new ModelListResult(List.of(new ModelInfo("gpt-4.1-mini", "GPT-4.1 mini", "OpenAI", 128000, 16384)), List.of(), null));
        when(modelFactory.createChatModel(Mockito.same(runtimeProfile))).thenReturn(Mockito.mock(ChatModel.class));

        LlmCallApplicationService.PreparedExecution preparedExecution = service.prepareExecution(LlmExecutionCommand.builder()
                .requestContext(new RequestContext("trace-default", "req-default", null, null, null, Map.of(), Map.of()))
                .modelSelection(new ModelSelection("OpenAI", null))
                .providerName("OpenAI")
                .prompt(LlmPrompt.singleUserMessage("system", "message"))
                .options(LlmExecutionOptions.builder().streamOutput(false).build())
                .requestBodyApiKeys(Map.of("OpenAI", "sk-body"))
                .build());

        ArgumentCaptor<com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionCommand> commandCaptor =
                ArgumentCaptor.forClass(com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionCommand.class);
        verify(runtimeResolutionService).resolve(commandCaptor.capture());
        assertEquals(ProviderRuntimeUseCase.LLM_CALL, commandCaptor.getValue().getUseCase());
        assertEquals("OpenAI", commandCaptor.getValue().getModelSelection().getProvider());
        assertEquals(null, commandCaptor.getValue().getModelSelection().getModel());
        assertEquals("gpt-4.1-mini", preparedExecution.getBridge().getModelSelection().getModel());
    }

    /**
     * chat 是用户主链路，缺 model 必须继续前置失败，不能偷偷落到 profile.defaultModel。
     */
    @Test
    void shouldRejectChatStreamMissingModelBeforeRuntimeResolution() {
        ProviderRuntimeResolutionService runtimeResolutionService = Mockito.mock(ProviderRuntimeResolutionService.class);
        LlmCallApplicationService service = new LlmCallApplicationService(
                Mockito.mock(ModelCatalogApplicationService.class),
                runtimeResolutionService,
                Mockito.mock(LangChain4jModelFactory.class),
                Mockito.mock(LangChain4jStreamingModelFactory.class),
                tokenLimitPolicy(),
                new ReasoningModelPolicy(),
                Mockito.mock(LangChain4jLlmExecutor.class),
                Mockito.mock(LangChain4jStreamingLlmExecutor.class));

        BizException exception = assertThrows(BizException.class, () -> service.prepareExecution(
                LlmExecutionCommand.builder()
                        .requestContext(new RequestContext("trace-chat-missing", "req-chat-missing", null, null, null, Map.of(), Map.of()))
                        .modelSelection(new ModelSelection("OpenAI", null))
                        .providerName("OpenAI")
                        .prompt(LlmPrompt.singleUserMessage("system", "message"))
                        .options(LlmExecutionOptions.builder().maxTokens(256).streamOutput(true).build())
                        .requestBodyApiKeys(Map.of("OpenAI", "sk-body"))
                        .build(),
                ProviderRuntimeUseCase.CHAT_STREAM));

        assertEquals(ErrorCodes.INVALID_MODEL, exception.getCode());
        Mockito.verifyNoInteractions(runtimeResolutionService);
    }

    /**
     * 验证同步入口仍会拒绝 streamOutput=true，避免外部契约被悄悄改变。
     */
    @Test
    void shouldRejectStreamingCommandForSynchronousExecute() {
        LlmCallApplicationService service = new LlmCallApplicationService(
                Mockito.mock(ModelCatalogApplicationService.class),
                Mockito.mock(ProviderRuntimeResolutionService.class),
                Mockito.mock(LangChain4jModelFactory.class),
                Mockito.mock(LangChain4jStreamingModelFactory.class),
                tokenLimitPolicy(),
                new ReasoningModelPolicy(),
                Mockito.mock(LangChain4jLlmExecutor.class),
                Mockito.mock(LangChain4jStreamingLlmExecutor.class));

        BizException exception = assertThrows(BizException.class, () -> service.execute(LlmExecutionCommand.builder()
                .requestContext(new RequestContext("trace-stream", "req-stream", null, null, null, Map.of(), Map.of()))
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o"))
                .providerName("OpenAI")
                .prompt(LlmPrompt.singleUserMessage("system", "message"))
                .options(LlmExecutionOptions.builder().maxTokens(256).streamOutput(true).build())
                .requestBodyApiKeys(Map.of())
                .build()));

        assertEquals(ErrorCodes.INVALID_REQUEST, exception.getCode());
    }


    /**
     * Native tool mode 继续走 LangChain4j streaming executor，不再回退到同步 completion/fallback。
     */
    @Test
    void shouldUseStreamingExecutorForNativeToolMode() {
        ModelCatalogApplicationService modelCatalogApplicationService = Mockito.mock(ModelCatalogApplicationService.class);
        ProviderRuntimeResolutionService runtimeResolutionService = Mockito.mock(ProviderRuntimeResolutionService.class);
        LangChain4jModelFactory modelFactory = Mockito.mock(LangChain4jModelFactory.class);
        LangChain4jStreamingModelFactory streamingModelFactory = Mockito.mock(LangChain4jStreamingModelFactory.class);
        LangChain4jLlmExecutor langChain4jLlmExecutor = Mockito.mock(LangChain4jLlmExecutor.class);
        LangChain4jStreamingLlmExecutor streamingLlmExecutor = Mockito.mock(LangChain4jStreamingLlmExecutor.class);
        LlmCallApplicationService service = new LlmCallApplicationService(
                modelCatalogApplicationService,
                runtimeResolutionService,
                modelFactory,
                streamingModelFactory,
                tokenLimitPolicy(),
                new ReasoningModelPolicy(),
                langChain4jLlmExecutor,
                streamingLlmExecutor);
        ProviderRuntimeProfile runtimeProfile = runtimeProfile("Deepseek", "deepseek-v4-flash", "https://api.deepseek.com", true);

        when(runtimeResolutionService.resolve(any())).thenReturn(ProviderRuntimeResolutionResult.builder()
                .runtimeProfile(runtimeProfile)
                .build());
        when(modelCatalogApplicationService.getModelsByProvider(Mockito.eq("Deepseek"), Mockito.any(ModelCatalogQuery.class)))
                .thenReturn(new ModelListResult(List.of(new ModelInfo("deepseek-v4-flash", "DeepSeek V4 Flash", "Deepseek", 128000, 8192)), List.of(), null));
        when(modelFactory.createChatModel(Mockito.same(runtimeProfile))).thenReturn(Mockito.mock(ChatModel.class));
        when(streamingModelFactory.createStreamingChatModel(Mockito.same(runtimeProfile)))
                .thenReturn(Mockito.mock(StreamingChatModel.class));
        when(streamingLlmExecutor.execute(any(), any(), any())).thenAnswer(invocation -> {
            Consumer<NativeToolCallEvent> toolConsumer = invocation.getArgument(2);
            toolConsumer.accept(new NativeToolCallEvent("call-1", "project_write_file", "{}"));
            return Flux.empty();
        });

        LlmCallApplicationService.PreparedExecution preparedExecution = service.prepareExecution(LlmExecutionCommand.builder()
                .requestContext(new RequestContext("trace-native", "req-native", null, null, null, Map.of(), Map.of()))
                .modelSelection(new ModelSelection("Deepseek", "deepseek-v4-flash"))
                .providerName("Deepseek")
                .prompt(LlmPrompt.singleUserMessage("system", "message"))
                .options(LlmExecutionOptions.builder().streamOutput(true).nativeToolMode(true).build())
                .build(), ProviderRuntimeUseCase.CHAT_STREAM);
        preparedExecution.getOptions().setNativeToolMode(true);

        List<NativeToolCallEvent> calls = new java.util.ArrayList<>();
        List<String> tokens = service.streamPreparedExecution(preparedExecution, ignored -> {
        }, calls::add).collectList().block();

        assertEquals(List.of(), tokens);
        assertEquals(1, calls.size());
        assertEquals("project_write_file", calls.get(0).toolName());
        verify(streamingLlmExecutor).execute(Mockito.same(preparedExecution), any(), any());
        Mockito.verifyNoInteractions(langChain4jLlmExecutor);
    }

    /**
     * structured event 流必须由 LangChain4j streaming executor 直接提供，包含 usage/finish。
     */
    @Test
    void shouldUseLangChain4jStructuredEventsForStreamPreparedEvents() {
        ModelCatalogApplicationService modelCatalogApplicationService = Mockito.mock(ModelCatalogApplicationService.class);
        ProviderRuntimeResolutionService runtimeResolutionService = Mockito.mock(ProviderRuntimeResolutionService.class);
        LangChain4jModelFactory modelFactory = Mockito.mock(LangChain4jModelFactory.class);
        LangChain4jStreamingModelFactory streamingModelFactory = Mockito.mock(LangChain4jStreamingModelFactory.class);
        LangChain4jStreamingLlmExecutor streamingLlmExecutor = Mockito.mock(LangChain4jStreamingLlmExecutor.class);
        LlmCallApplicationService service = new LlmCallApplicationService(
                modelCatalogApplicationService,
                runtimeResolutionService,
                modelFactory,
                streamingModelFactory,
                tokenLimitPolicy(),
                new ReasoningModelPolicy(),
                Mockito.mock(LangChain4jLlmExecutor.class),
                streamingLlmExecutor);

        when(streamingLlmExecutor.executeEvents(any(), any())).thenReturn(Flux.just(
                LlmStreamEvent.textDelta("hello"),
                LlmStreamEvent.usage(new LlmUsage(11, 22, 33)),
                LlmStreamEvent.finish("STOP")));

        LlmCallApplicationService.PreparedExecution preparedExecution = LlmCallApplicationService.PreparedExecution.builder()
                .requestContext(new RequestContext("trace-events", "req-events", null, null, null, Map.of(), Map.of()))
                .options(LlmExecutionOptions.builder().streamOutput(true).build())
                .build();

        List<LlmStreamEvent> events = service.streamPreparedEvents(preparedExecution).collectList().block();

        assertEquals(3, events.size());
        assertEquals(LlmStreamEvent.Type.TEXT_DELTA, events.get(0).getType());
        assertEquals("hello", events.get(0).getDelta());
        assertEquals(LlmStreamEvent.Type.USAGE, events.get(1).getType());
        assertEquals(33, events.get(1).getUsage().getTotalTokens());
        assertEquals(LlmStreamEvent.Type.FINISH, events.get(2).getType());
        assertEquals("STOP", events.get(2).getFinishReason());
    }

    private ProviderRuntimeProfile runtimeProfile(String provider, String model, String baseUrl, boolean legacyUsed) {
        ProviderCredentialRef credentialRef = ProviderCredentialRef.builder()
                .referenceId(legacyUsed ? "legacy:cookie" : "profile:workspace-default")
                .credentialSource(legacyUsed ? CredentialSource.LEGACY_COOKIE : CredentialSource.PROFILE_REFERENCE)
                .secretHint("sk-...1234")
                .managed(!legacyUsed)
                .legacy(legacyUsed)
                .build();
        return ProviderRuntimeProfile.builder()
                .provider(provider)
                .model(model)
                .resolvedScope(legacyUsed ? ProviderConfigScope.LEGACY : ProviderConfigScope.WORKSPACE)
                .endpoint(ProviderEndpoint.builder()
                        .baseUrl(baseUrl)
                        .openAiCompatible(true)
                        .localRuntime(false)
                        .build())
                .credentialRef(credentialRef)
                .runtimeCredential(ProviderRuntimeCredential.builder()
                        .provider(provider)
                        .source(credentialRef.getCredentialSource())
                        .credentialRefId(credentialRef.getReferenceId())
                        .secretHint("sk-...1234")
                        .apiKey("sk-live-secret")
                        .build())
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
                        .codingCapability(CodingCapability.builder()
                                .recommended(true)
                                .confidence(CapabilityConfidence.VERIFIED)
                                .rationale("适合编码")
                                .build())
                        .lifecycleStatus(ModelLifecycleStatus.AVAILABLE)
                        .capabilityConfidence(CapabilityConfidence.VERIFIED)
                        .capabilitySource(ModelCapabilitySource.STATIC_CATALOG)
                        .build())
                .resolutionTrace(ProviderResolutionTrace.builder()
                        .resolvedScope(legacyUsed ? ProviderConfigScope.LEGACY : ProviderConfigScope.WORKSPACE)
                        .legacyUsed(legacyUsed)
                        .secretHint("sk-...1234")
                        .credentialRefId(credentialRef.getReferenceId())
                        .credentialSource(credentialRef.getCredentialSource())
                        .build())
                .build();
    }

    private TokenLimitPolicy tokenLimitPolicy() {
        LlmPolicyConfig config = new LlmPolicyConfig();
        config.setMaxTokens(128000);
        config.setFallbackCompletionTokenCap(16384);
        config.setCompletionLimits(Map.of("OpenAI", 4096));
        return new TokenLimitPolicy(config);
    }
}
