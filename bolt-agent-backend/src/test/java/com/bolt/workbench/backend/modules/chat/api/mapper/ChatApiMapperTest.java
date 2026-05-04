package com.bolt.workbench.backend.modules.chat.api.mapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.contract.parser.BoltContractMessageParser;
import com.bolt.workbench.backend.contract.parser.BoltContractRequestMapper;
import com.bolt.workbench.backend.modules.chat.api.dto.ChatDesignSchemeDto;
import com.bolt.workbench.backend.modules.chat.api.dto.ChatMessageDto;
import com.bolt.workbench.backend.modules.chat.api.dto.ChatMessagePartDto;
import com.bolt.workbench.backend.modules.chat.api.dto.ChatModeDto;
import com.bolt.workbench.backend.modules.chat.api.dto.ChatRequestDto;
import com.bolt.workbench.backend.modules.chat.api.dto.ChatRuntimeOptionsDto;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.normalizer.ChatRequestNormalizer;
import com.bolt.workbench.backend.modules.chat.contract.parser.LegacyChatMessageModelParser;
import com.bolt.workbench.backend.modules.chat.contract.parser.LegacyChatRequestCompatibilityMapper;
import com.bolt.workbench.backend.modules.context.contract.dto.WorkspaceFileInputDto;
import com.bolt.workbench.backend.modules.context.contract.parser.LegacyModelProviderMessageParser;
import com.bolt.workbench.backend.modules.context.infrastructure.workspace.WorkspaceFileMapMapper;
import com.bolt.workbench.backend.modules.context.infrastructure.workspace.WorkspacePathNormalizer;
import com.bolt.workbench.backend.modules.model.api.dto.ProviderSettingDto;
import com.bolt.workbench.backend.modules.model.application.ProviderApplicationService;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ProviderCapabilities;
import com.bolt.workbench.backend.modules.model.domain.ProviderInfo;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CompositeCredentialResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderRuntimeConfig;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

class ChatApiMapperTest {

    /**
     * 验证旧消息 marker、runtimeOptions 与 cookie provider settings 会在归一化阶段统一收口。
     */
    @Test
    void shouldNormalizeLegacyMarkersAndCredentialInputs() {
        ProviderApplicationService providerApplicationService = Mockito.mock(ProviderApplicationService.class);
        CompositeCredentialResolver compositeCredentialResolver = Mockito.mock(CompositeCredentialResolver.class);
        ProviderRuntimeConfig runtimeConfig = ProviderRuntimeConfig.builder()
                .defaultBaseUrl("https://anthropic.example.com")
                .supportsCustomBaseUrl(true)
                .build();

        Mockito.when(providerApplicationService.requireProvider("Anthropic"))
                .thenReturn(provider("Anthropic", runtimeConfig));
        Mockito.when(providerApplicationService.resolveProviderSettings(any()))
                .thenReturn(Map.of("Anthropic", new ProviderSettingDto(true, "https://cookie.example.com", "claude-custom")));
        Mockito.when(compositeCredentialResolver.resolve(eq("Anthropic"), any(), any(), eq(runtimeConfig)))
                .thenReturn(ProviderCredentialContext.builder()
                        .providerName("Anthropic")
                        .apiKey("sk-test")
                        .baseUrl("https://cookie.example.com")
                        .build());

        ChatApiMapper mapper = mapper(providerApplicationService, compositeCredentialResolver);
        ChatRequestDto request = new ChatRequestDto();
        request.setMessages(List.of(messageWithLegacyMarkers()));
        request.setContextOptimization(true);
        request.setRuntimeOptions(new ChatRuntimeOptionsDto(4));
        request.setMaxLLMSteps(2);
        request.setApiKeys(Map.of("Anthropic", "sk-body"));
        request.setProvider(Map.of("name", "OpenAI"));
        request.setModel("gpt-5-mini");
        request.setDesignScheme(new ChatDesignSchemeDto("modern", Map.of("palette", "sunrise")));
        request.setChatMode(new ChatModeDto("build", Map.of()));

        RequestContext requestContext = new RequestContext("trace-1", "request-1", null, null, null, Map.of(), Map.of("providers", "..."));
        ChatExecutionCommand command = mapper.toExecutionCommand(request, requestContext);

        assertEquals("Anthropic", command.getProviderName());
        assertEquals("claude-3-7-sonnet", command.getModelSelection().getModel());
        assertEquals(4, command.getMaxLlmSteps());
        assertFalse(Boolean.TRUE.equals(command.getContextOptimization()));
        assertEquals("Build a new feature\n", command.getMessages().getFirst().getContent());
        assertEquals("build", command.getChatMode().getValue());
        assertInstanceOf(Map.class, command.getDesignScheme());
        assertEquals("sunrise", ((Map<?, ?>) command.getDesignScheme()).get("palette"));
        assertTrue(Boolean.TRUE.equals(command.getEnableContinuation()));
        assertFalse(Boolean.TRUE.equals(command.getEnableToolCalls()));

        ArgumentCaptor<Map<String, Object>> requestBodyCaptor = ArgumentCaptor.forClass(Map.class);
        Mockito.verify(compositeCredentialResolver).resolve(eq("Anthropic"), eq(requestContext), requestBodyCaptor.capture(), eq(runtimeConfig));
        assertEquals("Anthropic", requestBodyCaptor.getValue().get("provider"));
        assertEquals("sk-body", ((Map<?, ?>) requestBodyCaptor.getValue().get("apiKeys")).get("Anthropic"));
        assertEquals(Boolean.TRUE, requestBodyCaptor.getValue().get("enabled"));
        assertEquals("https://cookie.example.com", requestBodyCaptor.getValue().get("baseUrl"));
    }

    /**
     * 验证 files 非空时才开启 context，并在缺省 provider 下回退到默认 provider。
     */
    @Test
    void shouldUseDefaultProviderAndEnableContextWhenFilesExist() {
        ProviderApplicationService providerApplicationService = Mockito.mock(ProviderApplicationService.class);
        CompositeCredentialResolver compositeCredentialResolver = Mockito.mock(CompositeCredentialResolver.class);
        ProviderRuntimeConfig runtimeConfig = ProviderRuntimeConfig.builder().build();
        ModelProvider defaultProvider = provider("OpenAI", runtimeConfig);

        Mockito.when(providerApplicationService.defaultProvider()).thenReturn(defaultProvider);
        Mockito.when(providerApplicationService.requireProvider("OpenAI")).thenReturn(defaultProvider);
        Mockito.when(providerApplicationService.resolveProviderSettings(any())).thenReturn(Map.of());
        Mockito.when(compositeCredentialResolver.resolve(eq("OpenAI"), any(), any(), eq(runtimeConfig)))
                .thenReturn(ProviderCredentialContext.builder().providerName("OpenAI").build());

        ChatApiMapper mapper = mapper(providerApplicationService, compositeCredentialResolver);
        ChatRequestDto request = new ChatRequestDto();
        request.setMessages(List.of(simpleUserMessage("hello")));
        request.setContextOptimization(true);
        request.setFiles(Map.of("src/App.tsx", new WorkspaceFileInputDto("file", "console.log('hi')", false, null, null)));

        ChatExecutionCommand command = mapper.toExecutionCommand(
                request,
                new RequestContext("trace-2", "request-2", null, null, null, Map.of(), Map.of()));

        assertEquals("OpenAI", command.getProviderName());
        assertTrue(Boolean.TRUE.equals(command.getContextOptimization()));
        assertNotNull(command.getWorkspaceFiles());
        assertEquals(1, command.getWorkspaceFiles().allFiles().size());
        assertEquals("/home/project/src/App.tsx", command.getWorkspaceFiles().allFiles().iterator().next().getPath().getAbsolutePath());
        assertEquals("hello", command.getMessages().getFirst().getContent());
    }

    /**
     * T09：新协议可在请求体传 conversationId，旧协议不传时保持为空并由 begin 事务创建新会话。
     */
    @Test
    void shouldAcceptOptionalBodyConversationIdWithoutBreakingLegacyRequests() {
        ProviderApplicationService providerApplicationService = Mockito.mock(ProviderApplicationService.class);
        CompositeCredentialResolver compositeCredentialResolver = Mockito.mock(CompositeCredentialResolver.class);
        ProviderRuntimeConfig runtimeConfig = ProviderRuntimeConfig.builder().build();
        ModelProvider defaultProvider = provider("OpenAI", runtimeConfig);

        Mockito.when(providerApplicationService.defaultProvider()).thenReturn(defaultProvider);
        Mockito.when(providerApplicationService.requireProvider("OpenAI")).thenReturn(defaultProvider);
        Mockito.when(providerApplicationService.resolveProviderSettings(any())).thenReturn(Map.of());
        Mockito.when(compositeCredentialResolver.resolve(eq("OpenAI"), any(), any(), eq(runtimeConfig)))
                .thenReturn(ProviderCredentialContext.builder().providerName("OpenAI").build());

        ChatApiMapper mapper = mapper(providerApplicationService, compositeCredentialResolver);
        RequestContext legacyContext = new RequestContext("trace-legacy", "request-legacy", null, null, null, Map.of(), Map.of());
        ChatRequestDto legacyRequest = new ChatRequestDto();
        legacyRequest.setMessages(List.of(simpleUserMessage("legacy hello")));
        ChatExecutionCommand legacyCommand = mapper.toExecutionCommand(legacyRequest, legacyContext);

        assertEquals(null, legacyCommand.getRequestContext().getConversationId());

        ChatRequestDto appendRequest = new ChatRequestDto();
        appendRequest.setConversationId("101");
        appendRequest.setMessages(List.of(simpleUserMessage("append hello")));
        ChatExecutionCommand appendCommand = mapper.toExecutionCommand(appendRequest, legacyContext);

        assertEquals("101", appendCommand.getRequestContext().getConversationId());
    }

    private ChatApiMapper mapper(
            ProviderApplicationService providerApplicationService,
            CompositeCredentialResolver compositeCredentialResolver) {
        WorkspaceFileMapMapper workspaceFileMapMapper = new WorkspaceFileMapMapper(new WorkspacePathNormalizer());
        LegacyChatRequestCompatibilityMapper compatibilityMapper = new LegacyChatRequestCompatibilityMapper(
                providerApplicationService,
                new BoltContractRequestMapper(new BoltContractMessageParser()));
        ChatRequestNormalizer normalizer = new ChatRequestNormalizer(
                workspaceFileMapMapper,
                providerApplicationService,
                compositeCredentialResolver,
                new LegacyChatMessageModelParser(new BoltContractMessageParser()),
                compatibilityMapper,
                new LegacyModelProviderMessageParser());
        return new ChatApiMapper(compatibilityMapper, normalizer);
    }

    private ChatMessageDto messageWithLegacyMarkers() {
        ChatMessageDto message = new ChatMessageDto();
        message.setId("msg-1");
        message.setRole("user");
        message.setContent("""
                [Model: claude-3-7-sonnet]

                [Provider: Anthropic]

                Build a new feature
                """);
        message.setParts(List.of(new ChatMessagePartDto("text", "Build a new feature", null, null, null)));
        message.setAnnotations(List.of());
        message.setExperimentalAttachments(List.of());
        message.getExtra().put("messageExtra", true);
        return message;
    }

    private ChatMessageDto simpleUserMessage(String content) {
        ChatMessageDto message = new ChatMessageDto();
        message.setId("msg-2");
        message.setRole("user");
        message.setContent(content);
        message.setParts(List.of());
        message.setAnnotations(List.of());
        message.setExperimentalAttachments(List.of());
        return message;
    }

    private ModelProvider provider(String name, ProviderRuntimeConfig runtimeConfig) {
        return new ModelProvider() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public List<ModelInfo> staticModels() {
                return List.of();
            }

            @Override
            public ProviderInfo providerInfo() {
                return new ProviderInfo(name, List.of(), null, null, null);
            }

            @Override
            public ProviderRuntimeConfig runtimeConfig() {
                return runtimeConfig;
            }

            @Override
            public ProviderCapabilities capabilities() {
                return new ProviderCapabilities();
            }
        };
    }
}
