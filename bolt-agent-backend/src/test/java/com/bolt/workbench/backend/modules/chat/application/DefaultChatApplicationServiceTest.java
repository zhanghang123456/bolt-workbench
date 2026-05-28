package com.bolt.workbench.backend.modules.chat.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.nullable;

import com.bolt.workbench.backend.common.dto.ProviderConfigRefDto;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.contract.dto.stream.AnnotationEventDto;
import com.bolt.workbench.backend.contract.dto.stream.DoneEventDto;
import com.bolt.workbench.backend.contract.dto.stream.ErrorEventDto;
import com.bolt.workbench.backend.contract.dto.stream.ProgressEventDto;
import com.bolt.workbench.backend.contract.dto.stream.ProjectActionEventDto;
import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import com.bolt.workbench.backend.contract.dto.stream.TokenEventDto;
import com.bolt.workbench.backend.contract.dto.stream.UsageEventDto;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.continuation.DefaultChatContinuationOrchestrator;
import com.bolt.workbench.backend.modules.chat.application.persistence.ChatPersistenceOrchestrator;
import com.bolt.workbench.backend.modules.chat.application.persistence.ChatPersistenceSession;
import com.bolt.workbench.backend.modules.chat.application.persistence.ChatRunRecorder;
import com.bolt.workbench.backend.modules.chat.application.progress.DefaultChatProgressCoordinator;
import com.bolt.workbench.backend.modules.chat.application.projectaction.NativeBuildCompletionGate;
import com.bolt.workbench.backend.modules.chat.application.projectaction.NativeBuildManifestTracker;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionIncrementalJsonParser;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionStreamEventMapper;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionV2Emitter;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionValidator;
import com.bolt.workbench.backend.modules.chat.application.state.ChatRunStateGateway;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.application.tool.ChatNativeToolGate;
import com.bolt.workbench.backend.modules.chat.application.tool.ChatNativeToolSelection;
import com.bolt.workbench.backend.modules.chat.application.tool.NativeProjectActionEmitter;
import com.bolt.workbench.backend.modules.chat.application.tool.NativeToolCallAdapter;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptors;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolSpecificationMapper;
import com.bolt.workbench.backend.modules.chat.application.usage.DefaultChatUsageAccumulator;
import com.bolt.workbench.backend.modules.chat.domain.continuation.ChatContinuationPolicy;
import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversation;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessagePart;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessageRecord;
import com.bolt.workbench.backend.modules.chat.domain.role.ChatMessageRole;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunRecord;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunStatus;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEventType;
import com.bolt.workbench.backend.modules.context.application.ContextPreparationApplicationService;
import com.bolt.workbench.backend.modules.context.application.ContextPreparationCommand;
import com.bolt.workbench.backend.modules.context.application.ContextPreparationResult;
import com.bolt.workbench.backend.modules.context.application.ContextProperties;
import com.bolt.workbench.backend.modules.context.application.ContextUsage;
import com.bolt.workbench.backend.modules.context.application.persistence.ContextSnapshotRecorder;
import com.bolt.workbench.backend.modules.context.domain.ChatContextSummary;
import com.bolt.workbench.backend.modules.context.domain.CodeContextBuffer;
import com.bolt.workbench.backend.modules.context.domain.ContextAnnotationSnapshot;
import com.bolt.workbench.backend.modules.context.domain.ContextMessage;
import com.bolt.workbench.backend.modules.context.domain.ContextMessageRole;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.application.LlmExecutionCommand;
import com.bolt.workbench.backend.modules.llm.domain.LlmTextResult;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
import com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent;
import com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j.NativeToolCallEvent;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.domain.credential.ProviderCredentialRef;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderConfigScope;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderEndpoint;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfileId;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderResolutionTrace;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Hooks;
import reactor.test.StepVerifier;

class DefaultChatApplicationServiceTest {

    /**
     * fake 模式必须输出固定事件顺序，供 legacy 协议回放测试直接校验。
     */
    @Test
    void shouldReplayFixedFakeStreamWhenFakeModeEnabled() {
        FakeChatStreamFactory factory = new FakeChatStreamFactory(
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new ProjectActionStreamEventMapper());
        DefaultChatApplicationService service = new DefaultChatApplicationService(
                factory,
                Mockito.mock(ContextPreparationApplicationService.class),
                Mockito.mock(LlmCallApplicationService.class),
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new DefaultChatContinuationOrchestrator(),
                Mockito.mock(ChatPersistenceOrchestrator.class),
                Mockito.mock(ChatRunRecorder.class),
                Mockito.mock(ChatRunStateGateway.class),
                Mockito.mock(ContextSnapshotRecorder.class),
                new DefaultChatUsageAccumulator(),
                new ChatExceptionMapper(),
                new ContextProperties(),
                true,
                Duration.ofMillis(300));
        ChatExecutionCommand command = ChatExecutionCommand.builder()
                .requestContext(new RequestContext("trace-fake", "request-1", null, null, null, Map.of(), Map.of()))
                .build();

        List<StreamEventDto> events = service.stream(command).collectList().block();

        // fake stream 只回放结构化 ProjectAction 事件，不再输出 legacy boltArtifact/boltAction 文本 token。
        assertEquals(9, events.size());
        ProgressEventDto started = assertInstanceOf(ProgressEventDto.class, events.get(0));
        assertEquals("response", started.getStage());
        assertEquals("in-progress", started.getStatus());
        assertEquals(5, started.getOrder());
        assertEquals("Generating Response", started.getMessage());
        ProjectActionEventDto artifactOpen = assertInstanceOf(ProjectActionEventDto.class, events.get(1));
        assertEquals("artifact.open", artifactOpen.getEvent());
        assertEquals("fake-run", artifactOpen.getRunId());
        assertEquals("fake-artifact", artifactOpen.getArtifactId());
        assertEquals(1, artifactOpen.getSequence());
        assertEquals("Fake Replay", artifactOpen.getPayload().get("title"));
        ProjectActionEventDto fileOpen = assertInstanceOf(ProjectActionEventDto.class, events.get(2));
        assertEquals("file.open", fileOpen.getEvent());
        assertEquals("fake-action", fileOpen.getActionId());
        assertEquals(2, fileOpen.getSequence());
        assertEquals("src/App.tsx", fileOpen.getPayload().get("filePath"));
        assertEquals("write", fileOpen.getPayload().get("operation"));
        ProjectActionEventDto fileDelta = assertInstanceOf(ProjectActionEventDto.class, events.get(3));
        assertEquals("file.delta", fileDelta.getEvent());
        assertEquals(3, fileDelta.getSequence());
        assertEquals("Fake protocol replay content", fileDelta.getPayload().get("contentDelta"));
        ProjectActionEventDto fileClose = assertInstanceOf(ProjectActionEventDto.class, events.get(4));
        assertEquals("file.close", fileClose.getEvent());
        assertEquals(4, fileClose.getSequence());
        assertEquals(28L, ((Number) fileClose.getPayload().get("byteLength")).longValue());
        ProjectActionEventDto artifactClose = assertInstanceOf(ProjectActionEventDto.class, events.get(5));
        assertEquals("artifact.close", artifactClose.getEvent());
        assertEquals(5, artifactClose.getSequence());
        UsageEventDto usage = assertInstanceOf(UsageEventDto.class, events.get(6));
        assertEquals(24, usage.getInputTokens());
        assertEquals(42, usage.getOutputTokens());
        assertEquals(66, usage.getTotalTokens());
        ProgressEventDto completed = assertInstanceOf(ProgressEventDto.class, events.get(7));
        assertEquals("complete", completed.getStatus());
        assertEquals(6, completed.getOrder());
        DoneEventDto done = assertInstanceOf(DoneEventDto.class, events.get(8));
        assertEquals("stop", done.getFinishReason());
        assertEquals(66, done.getTotalTokens());
    }

    /**
     * 真实模式应先输出最小 progress 骨架，再把 llm token 原样透传为 legacy token 事件。
     */
    @Test
    void shouldBridgeRealStreamingTokensWhenFakeModeDisabled() {
        FakeChatStreamFactory factory = new FakeChatStreamFactory(
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new ProjectActionStreamEventMapper());
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        ChatPersistenceOrchestrator persistenceOrchestrator = Mockito.mock(ChatPersistenceOrchestrator.class);
        ChatRunRecorder chatRunRecorder = Mockito.mock(ChatRunRecorder.class);
        ChatRunStateGateway chatRunStateGateway = Mockito.mock(ChatRunStateGateway.class);
        Mockito.when(chatRunStateGateway.tryAcquireLock(any())).thenReturn(true);
        Mockito.when(persistenceOrchestrator.begin(any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(1001L).build())
                .userMessage(ChatMessageRecord.builder().id(1002L).build())
                .run(ChatRunRecord.builder().id(2002L).build())
                .build());
        Mockito.when(persistenceOrchestrator.complete(any(), any(), any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(1001L).build())
                .userMessage(ChatMessageRecord.builder().id(1002L).build())
                .assistantMessage(ChatMessageRecord.builder().id(1003L).build())
                .run(ChatRunRecord.builder().id(2002L).assistantMessageId(1003L).build())
                .build());
        stubPreparedExecution(llmCallApplicationService);
        Mockito.when(llmCallApplicationService.streamPreparedExecution(any(), nullable(Consumer.class)))
                .thenAnswer(invocation -> {
                    Consumer<LlmTextResult> completionConsumer = invocation.getArgument(1);
                    completionConsumer.accept(LlmTextResult.builder()
                            .finishReason("STOP")
                            .usage(new LlmUsage(3, 5, 8))
                            .build());
                    return Flux.just("hel", "lo");
                });

        DefaultChatApplicationService service = new DefaultChatApplicationService(
                factory,
                Mockito.mock(ContextPreparationApplicationService.class),
                llmCallApplicationService,
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new DefaultChatContinuationOrchestrator(),
                persistenceOrchestrator,
                chatRunRecorder,
                chatRunStateGateway,
                Mockito.mock(ContextSnapshotRecorder.class),
                new DefaultChatUsageAccumulator(),
                new ChatExceptionMapper(),
                new ContextProperties(),
                false,
                Duration.ofMillis(300));
        ChatExecutionCommand command = ChatExecutionCommand.builder()
                .requestContext(new RequestContext("trace-real", "request-2", null, null, null, Map.of(), Map.of()))
                .providerName("OpenAI")
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o-mini"))
                .providerConfig(new ProviderConfigRefDto("OpenAI", "default"))
                .requestBodyApiKeys(Map.of("OpenAI", "sk-test"))
                .messages(List.of(
                        new ChatMessage("sys", ChatMessageRole.SYSTEM, "You are helpful", List.of(), List.of(), List.of(), Map.of()),
                        new ChatMessage(
                                "user",
                                ChatMessageRole.USER,
                                List.of(Map.of("type", "text", "text", "hello")),
                                List.of(new ChatMessagePart("text", "hello", null, null, null, Map.of())),
                                List.of(),
                                List.of(),
                                Map.of()),
                        new ChatMessage("assistant", ChatMessageRole.ASSISTANT, "draft", List.of(), List.of(), List.of(), Map.of())))
                .build();

        List<StreamEventDto> events = service.stream(command).collectList().block();

        assertEquals(8, events.size());
        AnnotationEventDto beginMetadata = assertInstanceOf(AnnotationEventDto.class, events.get(0));
        assertEquals("chatRun", beginMetadata.getAnnotationType());
        assertEquals("1001", beginMetadata.getPayload().get("conversationId"));
        assertEquals("2002", beginMetadata.getPayload().get("runId"));
        assertEquals("1002", beginMetadata.getPayload().get("requestMessageId"));
        assertEquals("OpenAI", beginMetadata.getPayload().get("provider"));
        assertEquals("gpt-4o-mini", beginMetadata.getPayload().get("model"));
        assertEquals("profile-chat-stream", beginMetadata.getPayload().get("profileId"));
        assertEquals("LEGACY_COOKIE", beginMetadata.getPayload().get("credentialSource"));
        org.assertj.core.api.Assertions.assertThat(beginMetadata.getPayload()).doesNotContainKey("legacyUsed");
        ProgressEventDto started = assertInstanceOf(ProgressEventDto.class, events.get(1));
        assertEquals("in-progress", started.getStatus());
        assertEquals("hel", assertInstanceOf(TokenEventDto.class, events.get(2)).getToken());
        assertEquals("lo", assertInstanceOf(TokenEventDto.class, events.get(3)).getToken());
        AnnotationEventDto completionMetadata = assertInstanceOf(AnnotationEventDto.class, events.get(4));
        assertEquals("chatRun", completionMetadata.getAnnotationType());
        assertEquals("1003", completionMetadata.getPayload().get("assistantMessageId"));
        assertEquals("STOP", completionMetadata.getPayload().get("finishReason"));
        UsageEventDto usage = assertInstanceOf(UsageEventDto.class, events.get(5));
        assertEquals(3, usage.getInputTokens());
        assertEquals(8, usage.getTotalTokens());
        ProgressEventDto completed = assertInstanceOf(ProgressEventDto.class, events.get(6));
        assertEquals("complete", completed.getStatus());
        DoneEventDto done = assertInstanceOf(DoneEventDto.class, events.get(7));
        assertEquals("STOP", done.getFinishReason());
        assertEquals(8, done.getTotalTokens());

        ArgumentCaptor<LlmExecutionCommand> commandCaptor = ArgumentCaptor.forClass(LlmExecutionCommand.class);
        Mockito.verify(llmCallApplicationService)
                .prepareExecution(commandCaptor.capture(), Mockito.eq(ProviderRuntimeUseCase.CHAT_STREAM));
        LlmExecutionCommand llmCommand = commandCaptor.getValue();
        assertEquals("OpenAI", llmCommand.getProviderName());
        assertEquals("gpt-4o-mini", llmCommand.getModelSelection().getModel());
        assertEquals(Boolean.TRUE, llmCommand.getOptions().getStreamOutput());
        assertEquals("default", llmCommand.getProviderConfig().getConfigKey());
        assertEquals("sk-test", llmCommand.getRequestBodyApiKeys().get("OpenAI"));
        assertEquals("You are helpful", llmCommand.getPrompt().getSystem());
        assertEquals(2, llmCommand.getPrompt().getMessages().size());
        assertEquals("hello", llmCommand.getPrompt().getMessages().get(0).getContent());
        assertEquals("draft", llmCommand.getPrompt().getMessages().get(1).getContent());
        Mockito.verify(chatRunRecorder).markStreaming(any());
        Mockito.verify(chatRunRecorder, Mockito.never()).markContextPreparing(any());
        Mockito.verify(chatRunRecorder, Mockito.never()).markContextPrepared(any(), any());
    }

    /**
     * T05：typed v2 主链路应消费 LlmStreamEvent，忽略 reasoning，并按 run/message 终态收口。
     */
    @Test
    void shouldStreamTypedV2EventsAndIgnoreReasoningByDefault() {
        FakeChatStreamFactory factory = new FakeChatStreamFactory(
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new ProjectActionStreamEventMapper());
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        ChatPersistenceOrchestrator persistenceOrchestrator = Mockito.mock(ChatPersistenceOrchestrator.class);
        ChatRunRecorder chatRunRecorder = Mockito.mock(ChatRunRecorder.class);
        ChatRunStateGateway chatRunStateGateway = Mockito.mock(ChatRunStateGateway.class);
        Mockito.when(chatRunStateGateway.tryAcquireLock(any())).thenReturn(true);
        Mockito.when(persistenceOrchestrator.begin(any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(2101L).build())
                .userMessage(ChatMessageRecord.builder().id(2102L).build())
                .run(ChatRunRecord.builder().id(2103L).build())
                .build());
        Mockito.when(persistenceOrchestrator.complete(any(), any(), any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(2101L).build())
                .userMessage(ChatMessageRecord.builder().id(2102L).build())
                .assistantMessage(ChatMessageRecord.builder().id(2104L).build())
                .run(ChatRunRecord.builder().id(2103L).assistantMessageId(2104L).build())
                .build());
        stubPreparedExecution(llmCallApplicationService);
        Mockito.when(llmCallApplicationService.streamPreparedEvents(any()))
                .thenReturn(Flux.just(
                        LlmStreamEvent.textDelta("hel"),
                        LlmStreamEvent.reasoningDelta("hidden reasoning"),
                        LlmStreamEvent.textDelta("lo"),
                        LlmStreamEvent.finish("tool_calls")));

        DefaultChatApplicationService service = new DefaultChatApplicationService(
                factory,
                Mockito.mock(ContextPreparationApplicationService.class),
                llmCallApplicationService,
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new DefaultChatContinuationOrchestrator(),
                persistenceOrchestrator,
                chatRunRecorder,
                chatRunStateGateway,
                Mockito.mock(ContextSnapshotRecorder.class),
                new DefaultChatUsageAccumulator(),
                new ChatExceptionMapper(),
                new ContextProperties(),
                false,
                Duration.ofMillis(300));
        ChatExecutionCommand command = ChatExecutionCommand.builder()
                .requestContext(new RequestContext("trace-v2", "request-v2", null, null, null, Map.of(), Map.of()))
                .providerName("OpenAI")
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o-mini"))
                .messages(List.of(new ChatMessage("user", ChatMessageRole.USER, "hello", List.of(), List.of(), List.of(), Map.of())))
                .build();

        List<ChatStreamEvent> events = service.streamV2(command).collectList().block();

        assertEquals(5, events.size());
        assertEquals(ChatStreamEventType.RUN_STARTED, events.get(0).getType());
        assertEquals("2103", events.get(0).getData().get("runId"));
        assertEquals(ChatStreamEventType.MESSAGE_DELTA, events.get(1).getType());
        assertEquals("hel", events.get(1).getData().get("delta"));
        assertEquals(ChatStreamEventType.MESSAGE_DELTA, events.get(2).getType());
        assertEquals("lo", events.get(2).getData().get("delta"));
        assertEquals(ChatStreamEventType.MESSAGE_COMPLETED, events.get(3).getType());
        assertEquals(5, events.get(3).getData().get("contentLength"));
        assertEquals("tool_calls", events.get(3).getData().get("finishReason"));
        assertEquals(ChatStreamEventType.RUN_COMPLETED, events.get(4).getType());
        assertEquals("tool_calls", events.get(4).getData().get("finishReason"));
        org.assertj.core.api.Assertions.assertThat(events)
                .noneMatch(event -> ChatStreamEventType.REASONING_DELTA.equals(event.getType()))
                .noneMatch(event -> String.valueOf(event.getData()).contains("hidden reasoning"));
        Mockito.verify(chatRunRecorder).markStreaming(any());
        Mockito.verify(persistenceOrchestrator).complete(any(), any(), Mockito.eq("hello"));
    }

    /**
     * T06：streamV2 应从 native tool arguments delta 增量输出 project.action.*，且不透出高频 arguments_delta。
     */
    @Test
    void shouldStreamTypedV2ProjectActionEventsFromToolArgumentsDelta() {
        FakeChatStreamFactory factory = new FakeChatStreamFactory(
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new ProjectActionStreamEventMapper());
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        ChatPersistenceOrchestrator persistenceOrchestrator = Mockito.mock(ChatPersistenceOrchestrator.class);
        ChatRunRecorder chatRunRecorder = Mockito.mock(ChatRunRecorder.class);
        ChatRunStateGateway chatRunStateGateway = Mockito.mock(ChatRunStateGateway.class);
        Mockito.when(chatRunStateGateway.tryAcquireLock(any())).thenReturn(true);
        Mockito.when(persistenceOrchestrator.begin(any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(2301L).build())
                .userMessage(ChatMessageRecord.builder().id(2302L).build())
                .run(ChatRunRecord.builder().id(2303L).build())
                .build());
        Mockito.when(persistenceOrchestrator.complete(any(), any(), any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(2301L).build())
                .userMessage(ChatMessageRecord.builder().id(2302L).build())
                .assistantMessage(ChatMessageRecord.builder().id(2304L).build())
                .run(ChatRunRecord.builder().id(2303L).assistantMessageId(2304L).build())
                .build());
        stubPreparedExecution(llmCallApplicationService);
        Mockito.when(llmCallApplicationService.streamPreparedEvents(any()))
                .thenReturn(Flux.just(
                        LlmStreamEvent.builder()
                                .type(LlmStreamEvent.Type.TOOL_CALL_STARTED)
                                .toolCallId("call-v2-file")
                                .toolName(ProjectActionToolDescriptors.PROJECT_WRITE_FILE)
                                .build(),
                        LlmStreamEvent.builder()
                                .type(LlmStreamEvent.Type.TOOL_CALL_ARGUMENTS_DELTA)
                                .toolCallId("call-v2-file")
                                .toolName(ProjectActionToolDescriptors.PROJECT_WRITE_FILE)
                                .argumentsDelta("{\"schemaVersion\":\"project-action.v1\",\"filePath\":\"src/App.tsx\",\"operation\":\"write\",\"content\":\"hel")
                                .build(),
                        LlmStreamEvent.builder()
                                .type(LlmStreamEvent.Type.TOOL_CALL_ARGUMENTS_DELTA)
                                .toolCallId("call-v2-file")
                                .toolName(ProjectActionToolDescriptors.PROJECT_WRITE_FILE)
                                .argumentsDelta("lo\"}")
                                .build(),
                        LlmStreamEvent.builder()
                                .type(LlmStreamEvent.Type.TOOL_CALL_COMPLETED)
                                .toolCallId("call-v2-file")
                                .toolName(ProjectActionToolDescriptors.PROJECT_WRITE_FILE)
                                .build(),
                        LlmStreamEvent.finish("tool_calls")));

        DefaultChatApplicationService service = new DefaultChatApplicationService(
                factory,
                Mockito.mock(ContextPreparationApplicationService.class),
                llmCallApplicationService,
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new DefaultChatContinuationOrchestrator(),
                persistenceOrchestrator,
                chatRunRecorder,
                chatRunStateGateway,
                Mockito.mock(ContextSnapshotRecorder.class),
                new DefaultChatUsageAccumulator(),
                new ChatExceptionMapper(),
                new ContextProperties(),
                false,
                Duration.ofMillis(300));
        service.setProjectActionV2Emitter(new ProjectActionV2Emitter(
                new ProjectActionValidator(),
                new ProjectActionIncrementalJsonParser(new com.fasterxml.jackson.databind.ObjectMapper())));
        ChatExecutionCommand command = ChatExecutionCommand.builder()
                .requestContext(new RequestContext("trace-v2-project", "request-v2-project", null, null, null, Map.of(), Map.of()))
                .providerName("OpenAI")
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o-mini"))
                .messages(List.of(new ChatMessage("user", ChatMessageRole.USER, "write file", List.of(), List.of(), List.of(), Map.of())))
                .build();

        List<ChatStreamEvent> events = service.streamV2(command).collectList().block();
        List<ChatStreamEventType> projectActionTypes = events.stream()
                .map(ChatStreamEvent::getType)
                .filter(type -> type.name().startsWith("PROJECT_ACTION"))
                .toList();

        assertEquals(List.of(
                ChatStreamEventType.PROJECT_ACTION_ARTIFACT_OPENED,
                ChatStreamEventType.PROJECT_ACTION_FILE_OPENED,
                ChatStreamEventType.PROJECT_ACTION_FILE_DELTA,
                ChatStreamEventType.PROJECT_ACTION_FILE_DELTA,
                ChatStreamEventType.PROJECT_ACTION_FILE_CLOSED), projectActionTypes);
        ChatStreamEvent closed = events.stream()
                .filter(event -> ChatStreamEventType.PROJECT_ACTION_FILE_CLOSED.equals(event.getType()))
                .findFirst()
                .orElseThrow();
        assertEquals(5, closed.getData().get("byteLength"));
        assertEquals("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824", closed.getData().get("sha256"));
        List<ChatStreamEventType> eventTypes = events.stream().map(ChatStreamEvent::getType).toList();
        assertTrue(eventTypes.indexOf(ChatStreamEventType.PROJECT_ACTION_FILE_CLOSED)
                < eventTypes.indexOf(ChatStreamEventType.TOOL_CALL_COMPLETED));
        org.assertj.core.api.Assertions.assertThat(events)
                .noneMatch(event -> String.valueOf(event.getData()).contains("argumentsDelta"))
                .noneMatch(event -> ChatStreamEventType.TOOL_CALL_DELTA.equals(event.getType()))
                .anyMatch(event -> ChatStreamEventType.TOOL_CALL_STARTED.equals(event.getType()))
                .anyMatch(event -> ChatStreamEventType.TOOL_CALL_COMPLETED.equals(event.getType()));
    }

    /**
     * manifest 声明缺文件时应触发一次 repair，并在补齐 missing files 后才允许 run.completed。
     */
    @Test
    void shouldRepairTypedV2NativeBuildUntilManifestFilesAreComplete() {
        FakeChatStreamFactory factory = new FakeChatStreamFactory(
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new ProjectActionStreamEventMapper());
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        ChatPersistenceOrchestrator persistenceOrchestrator = Mockito.mock(ChatPersistenceOrchestrator.class);
        ChatRunRecorder chatRunRecorder = Mockito.mock(ChatRunRecorder.class);
        ChatRunStateGateway chatRunStateGateway = Mockito.mock(ChatRunStateGateway.class);
        Mockito.when(chatRunStateGateway.tryAcquireLock(any())).thenReturn(true);
        Mockito.when(persistenceOrchestrator.begin(any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(2601L).build())
                .userMessage(ChatMessageRecord.builder().id(2602L).build())
                .run(ChatRunRecord.builder().id(2603L).build())
                .build());
        Mockito.when(persistenceOrchestrator.complete(any(), any(), any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(2601L).build())
                .userMessage(ChatMessageRecord.builder().id(2602L).build())
                .assistantMessage(ChatMessageRecord.builder().id(2604L).build())
                .run(ChatRunRecord.builder().id(2603L).assistantMessageId(2604L).build())
                .build());
        Mockito.when(llmCallApplicationService.prepareExecution(any(LlmExecutionCommand.class), Mockito.eq(ProviderRuntimeUseCase.CHAT_STREAM)))
                .thenAnswer(invocation -> preparedExecutionWithToolCalling(invocation.getArgument(0)));
        AtomicInteger attempt = new AtomicInteger();
        Mockito.when(llmCallApplicationService.streamPreparedEvents(any()))
                .thenAnswer(invocation -> {
                    int currentAttempt = attempt.getAndIncrement();
                    if (currentAttempt == 0) {
                        return Flux.just(
                                LlmStreamEvent.builder()
                                        .type(LlmStreamEvent.Type.TOOL_CALL_ARGUMENTS_DELTA)
                                        .toolCallId("manifest-1")
                                        .toolName(ProjectActionToolDescriptors.PROJECT_DECLARE_MANIFEST)
                                        .argumentsDelta("{\"schemaVersion\":\"project-action.v1\",\"requiredFiles\":[\"package.json\",\"src/App.tsx\"]}")
                                        .build(),
                                LlmStreamEvent.builder()
                                        .type(LlmStreamEvent.Type.TOOL_CALL_COMPLETED)
                                        .toolCallId("manifest-1")
                                        .toolName(ProjectActionToolDescriptors.PROJECT_DECLARE_MANIFEST)
                                        .build(),
                                LlmStreamEvent.builder()
                                        .type(LlmStreamEvent.Type.TOOL_CALL_ARGUMENTS_DELTA)
                                        .toolCallId("write-1")
                                        .toolName(ProjectActionToolDescriptors.PROJECT_WRITE_FILE)
                                        .argumentsDelta("{\"schemaVersion\":\"project-action.v1\",\"filePath\":\"package.json\",\"operation\":\"write\",\"content\":\"{}\"}")
                                        .build(),
                                LlmStreamEvent.builder()
                                        .type(LlmStreamEvent.Type.TOOL_CALL_COMPLETED)
                                        .toolCallId("write-1")
                                        .toolName(ProjectActionToolDescriptors.PROJECT_WRITE_FILE)
                                        .build(),
                                LlmStreamEvent.finish("tool_calls"));
                    }
                    return Flux.just(
                            LlmStreamEvent.builder()
                                    .type(LlmStreamEvent.Type.TOOL_CALL_ARGUMENTS_DELTA)
                                    .toolCallId("write-2")
                                    .toolName(ProjectActionToolDescriptors.PROJECT_WRITE_FILE)
                                    .argumentsDelta("{\"schemaVersion\":\"project-action.v1\",\"filePath\":\"src/App.tsx\",\"operation\":\"write\",\"content\":\"export default function App() { return null; }\"}")
                                    .build(),
                            LlmStreamEvent.builder()
                                    .type(LlmStreamEvent.Type.TOOL_CALL_COMPLETED)
                                    .toolCallId("write-2")
                                    .toolName(ProjectActionToolDescriptors.PROJECT_WRITE_FILE)
                                    .build(),
                            LlmStreamEvent.finish("tool_calls"));
                });

        DefaultChatApplicationService service = new DefaultChatApplicationService(
                factory,
                Mockito.mock(ContextPreparationApplicationService.class),
                llmCallApplicationService,
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new DefaultChatContinuationOrchestrator(),
                persistenceOrchestrator,
                chatRunRecorder,
                chatRunStateGateway,
                Mockito.mock(ContextSnapshotRecorder.class),
                new DefaultChatUsageAccumulator(),
                new ChatExceptionMapper(),
                new ContextProperties(),
                false,
                Duration.ofMillis(300));
        ChatNativeToolGate gate = Mockito.mock(ChatNativeToolGate.class);
        Mockito.when(gate.select(any(ModelCapabilityProfile.class)))
                .thenReturn(ChatNativeToolSelection.enabled(ProjectActionToolDescriptors.BASIC_SET));
        service.setChatNativeToolGate(gate);
        service.setProjectActionToolSpecificationMapper(new ProjectActionToolSpecificationMapper(new com.fasterxml.jackson.databind.ObjectMapper()));
        service.setProjectActionV2Emitter(new ProjectActionV2Emitter(
                new ProjectActionValidator(),
                new ProjectActionIncrementalJsonParser(new com.fasterxml.jackson.databind.ObjectMapper())));
        service.setNativeBuildManifestTracker(new NativeBuildManifestTracker(
                new ProjectActionValidator(),
                new ProjectActionIncrementalJsonParser(new com.fasterxml.jackson.databind.ObjectMapper())));
        service.setNativeBuildCompletionGate(new NativeBuildCompletionGate());

        ChatExecutionCommand command = ChatExecutionCommand.builder()
                .requestContext(new RequestContext("trace-v2-repair", "request-v2-repair", null, null, null, Map.of(), Map.of()))
                .providerName("OpenAI")
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o-mini"))
                .chatMode(new com.bolt.workbench.backend.modules.chat.domain.mode.ChatMode("build"))
                .messages(List.of(new ChatMessage("user", ChatMessageRole.USER, "build app", List.of(), List.of(), List.of(), Map.of())))
                .build();

        List<ChatStreamEvent> events = service.streamV2(command).collectList().block();

        org.assertj.core.api.Assertions.assertThat(events)
                .noneMatch(event -> ChatStreamEventType.RUN_FAILED.equals(event.getType()))
                .anyMatch(event -> ChatStreamEventType.RUN_COMPLETED.equals(event.getType()))
                .anyMatch(event -> ChatStreamEventType.PROJECT_ACTION_FILE_CLOSED.equals(event.getType())
                        && "package.json".equals(event.getData().get("path")))
                .anyMatch(event -> ChatStreamEventType.PROJECT_ACTION_FILE_CLOSED.equals(event.getType())
                        && "src/App.tsx".equals(event.getData().get("path")));
        List<ChatStreamEvent> projectActionEvents = events.stream()
                .filter(event -> event.getType().name().startsWith("PROJECT_ACTION"))
                .toList();
        org.assertj.core.api.Assertions.assertThat(projectActionEvents)
                .filteredOn(event -> ChatStreamEventType.PROJECT_ACTION_ARTIFACT_OPENED.equals(event.getType()))
                .hasSize(1);
        org.assertj.core.api.Assertions.assertThat(projectActionEvents.stream()
                        .map(event -> (Integer) event.getData().get("sequence"))
                        .toList())
                .doesNotHaveDuplicates()
                .isSorted();
        Integer packageClosedSequence = projectActionEvents.stream()
                .filter(event -> ChatStreamEventType.PROJECT_ACTION_FILE_CLOSED.equals(event.getType()))
                .filter(event -> "package.json".equals(event.getData().get("path")))
                .map(event -> (Integer) event.getData().get("sequence"))
                .findFirst()
                .orElseThrow();
        Integer repairClosedSequence = projectActionEvents.stream()
                .filter(event -> ChatStreamEventType.PROJECT_ACTION_FILE_CLOSED.equals(event.getType()))
                .filter(event -> "src/App.tsx".equals(event.getData().get("path")))
                .map(event -> (Integer) event.getData().get("sequence"))
                .findFirst()
                .orElseThrow();
        assertTrue(repairClosedSequence > packageClosedSequence);
        Mockito.verify(llmCallApplicationService, Mockito.times(2)).streamPreparedEvents(any());
        Mockito.verify(persistenceOrchestrator).complete(any(), any(), any());
    }

    /**
     * T05：provider stream 错误应转成安全 run.failed，不能把敏感 provider 原文透出。
     */
    @Test
    void shouldMapTypedV2ProviderErrorToSafeRunFailed() {
        FakeChatStreamFactory factory = new FakeChatStreamFactory(
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new ProjectActionStreamEventMapper());
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        ChatPersistenceOrchestrator persistenceOrchestrator = Mockito.mock(ChatPersistenceOrchestrator.class);
        ChatRunRecorder chatRunRecorder = Mockito.mock(ChatRunRecorder.class);
        ChatRunStateGateway chatRunStateGateway = Mockito.mock(ChatRunStateGateway.class);
        Mockito.when(chatRunStateGateway.tryAcquireLock(any())).thenReturn(true);
        Mockito.when(persistenceOrchestrator.begin(any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(2201L).build())
                .userMessage(ChatMessageRecord.builder().id(2202L).build())
                .run(ChatRunRecord.builder().id(2203L).build())
                .build());
        Mockito.when(persistenceOrchestrator.fail(any(), any(), any(), any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(2201L).build())
                .userMessage(ChatMessageRecord.builder().id(2202L).build())
                .run(ChatRunRecord.builder().id(2203L).status(ChatRunStatus.FAILED.name()).build())
                .build());
        stubPreparedExecution(llmCallApplicationService);
        Mockito.when(llmCallApplicationService.streamPreparedEvents(any()))
                .thenReturn(Flux.just(LlmStreamEvent.error(
                        com.bolt.workbench.backend.common.constants.ErrorCodes.CREDENTIAL_INVALID,
                        "provider rejected api key sk-live-secret")));

        DefaultChatApplicationService service = new DefaultChatApplicationService(
                factory,
                Mockito.mock(ContextPreparationApplicationService.class),
                llmCallApplicationService,
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new DefaultChatContinuationOrchestrator(),
                persistenceOrchestrator,
                chatRunRecorder,
                chatRunStateGateway,
                Mockito.mock(ContextSnapshotRecorder.class),
                new DefaultChatUsageAccumulator(),
                new ChatExceptionMapper(),
                new ContextProperties(),
                false,
                Duration.ofMillis(300));
        ChatExecutionCommand command = ChatExecutionCommand.builder()
                .requestContext(new RequestContext("trace-v2-error", "request-v2-error", null, null, null, Map.of(), Map.of()))
                .providerName("OpenAI")
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o-mini"))
                .messages(List.of(new ChatMessage("user", ChatMessageRole.USER, "hello", List.of(), List.of(), List.of(), Map.of())))
                .build();

        List<ChatStreamEvent> events = service.streamV2(command).collectList().block();

        assertEquals(2, events.size());
        assertEquals(ChatStreamEventType.RUN_STARTED, events.get(0).getType());
        assertEquals(ChatStreamEventType.RUN_FAILED, events.get(1).getType());
        assertEquals(com.bolt.workbench.backend.common.constants.ErrorCodes.CREDENTIAL_INVALID, events.get(1).getData().get("code"));
        assertEquals("Invalid or missing API key", events.get(1).getData().get("message"));
        org.assertj.core.api.Assertions.assertThat(String.valueOf(events.get(1).getData()))
                .doesNotContain("sk-live-secret")
                .doesNotContain("provider rejected");
        Mockito.verify(persistenceOrchestrator, Mockito.never()).complete(any(), any(), any());
    }

    /**
     * T08：typed SSE v2 在 client abort/cancel flag 场景必须走 CANCELLED 终态并释放运行态锁。
     */
    @Test
    void shouldCancelTypedV2RunAndReleaseRunStateWhenCancelled() {
        FakeChatStreamFactory factory = new FakeChatStreamFactory(
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new ProjectActionStreamEventMapper());
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        ChatPersistenceOrchestrator persistenceOrchestrator = Mockito.mock(ChatPersistenceOrchestrator.class);
        ChatRunStateGateway chatRunStateGateway = Mockito.mock(ChatRunStateGateway.class);
        Mockito.when(chatRunStateGateway.tryAcquireLock("2403")).thenReturn(true);
        Mockito.when(chatRunStateGateway.isCancelled("2403")).thenReturn(true);
        Mockito.when(persistenceOrchestrator.begin(any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(2401L).build())
                .userMessage(ChatMessageRecord.builder().id(2402L).build())
                .run(ChatRunRecord.builder().id(2403L).build())
                .build());
        Mockito.when(persistenceOrchestrator.cancel(any(), any(), any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(2401L).build())
                .userMessage(ChatMessageRecord.builder().id(2402L).build())
                .run(ChatRunRecord.builder().id(2403L).status(ChatRunStatus.CANCELLED.name()).build())
                .build());
        stubPreparedExecution(llmCallApplicationService);
        Mockito.when(llmCallApplicationService.streamPreparedEvents(any()))
                .thenReturn(Flux.never());

        DefaultChatApplicationService service = new DefaultChatApplicationService(
                factory,
                Mockito.mock(ContextPreparationApplicationService.class),
                llmCallApplicationService,
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new DefaultChatContinuationOrchestrator(),
                persistenceOrchestrator,
                Mockito.mock(ChatRunRecorder.class),
                chatRunStateGateway,
                Mockito.mock(ContextSnapshotRecorder.class),
                new DefaultChatUsageAccumulator(),
                new ChatExceptionMapper(),
                new ContextProperties(),
                false,
                Duration.ofMillis(1));
        ChatExecutionCommand command = ChatExecutionCommand.builder()
                .requestContext(new RequestContext("trace-v2-cancel", "request-v2-cancel", null, null, null, Map.of(), Map.of()))
                .providerName("OpenAI")
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o-mini"))
                .messages(List.of(new ChatMessage("user", ChatMessageRole.USER, "cancel me", List.of(), List.of(), List.of(), Map.of())))
                .build();

        AtomicReference<Throwable> droppedError = new AtomicReference<>();
        Hooks.onErrorDropped(droppedError::set);
        try {
            StepVerifier.create(service.streamV2(command))
                    .expectNextMatches(event -> ChatStreamEventType.RUN_STARTED.equals(event.getType()))
                    .expectNextMatches(event -> ChatStreamEventType.RUN_FAILED.equals(event.getType()))
                    .verifyComplete();
            assertNull(droppedError.get());
        } finally {
            Hooks.resetOnErrorDropped();
        }

        Mockito.verify(persistenceOrchestrator).cancel(any(), any(), any());
        Mockito.verify(persistenceOrchestrator, Mockito.never()).fail(any(), any(), any(), any());
        Mockito.verify(persistenceOrchestrator, Mockito.never()).complete(any(), any(), any());
        Mockito.verify(chatRunStateGateway).releaseLock("2403");
    }

    /**
     * context 打开且存在 files 时，应该先输出 summary/context progress 和 annotation，再继续真实 token 流。
     */
    @Test
    void shouldEmitContextProgressAndAnnotationsBeforeRealTokens() {
        FakeChatStreamFactory factory = new FakeChatStreamFactory(
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new ProjectActionStreamEventMapper());
        ContextPreparationApplicationService contextPreparationApplicationService = Mockito.mock(ContextPreparationApplicationService.class);
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        stubPreparedExecution(llmCallApplicationService);
        Mockito.when(llmCallApplicationService.streamPreparedExecution(any(), nullable(Consumer.class)))
                .thenAnswer(invocation -> {
                    Consumer<LlmTextResult> completionConsumer = invocation.getArgument(1);
                    completionConsumer.accept(LlmTextResult.builder()
                            .finishReason("LENGTH")
                            .usage(new LlmUsage(7, 8, 15))
                            .build());
                    return Flux.just("reply");
                });
        ChatPersistenceOrchestrator persistenceOrchestrator = Mockito.mock(ChatPersistenceOrchestrator.class);
        ChatRunRecorder chatRunRecorder = Mockito.mock(ChatRunRecorder.class);
        ChatRunStateGateway chatRunStateGateway = Mockito.mock(ChatRunStateGateway.class);
        ContextSnapshotRecorder contextSnapshotRecorder = Mockito.mock(ContextSnapshotRecorder.class);
        Mockito.when(chatRunStateGateway.tryAcquireLock(any())).thenReturn(true);
        Mockito.when(persistenceOrchestrator.begin(any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(3001L).build())
                .userMessage(ChatMessageRecord.builder().id(3002L).build())
                .run(ChatRunRecord.builder().id(3003L).build())
                .build());
        Mockito.when(persistenceOrchestrator.complete(any(), any(), any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(3001L).build())
                .userMessage(ChatMessageRecord.builder().id(3002L).build())
                .assistantMessage(ChatMessageRecord.builder().id(3004L).build())
                .run(ChatRunRecord.builder().id(3003L).assistantMessageId(3004L).build())
                .build());
        Mockito.when(contextSnapshotRecorder.record(any(), any(), any(), any())).thenReturn(4004L);
        Mockito.when(contextPreparationApplicationService.prepare(any(), any()))
                .thenAnswer(invocation -> {
                    var sink = (com.bolt.workbench.backend.modules.context.application.ContextProgressSink) invocation.getArgument(1);
                    sink.emit(com.bolt.workbench.backend.modules.context.application.ContextProgressSink.ContextProgressUpdate.of(
                            "summary",
                            "in-progress",
                            "Analysing Request"));
                    sink.emit(com.bolt.workbench.backend.modules.context.application.ContextProgressSink.ContextProgressUpdate.of(
                            "summary",
                            "complete",
                            "Analysis Complete"));
                    sink.emit(com.bolt.workbench.backend.modules.context.application.ContextProgressSink.ContextProgressUpdate.of(
                            "context",
                            "in-progress",
                            "Determining Files to Read"));
                    sink.emit(com.bolt.workbench.backend.modules.context.application.ContextProgressSink.ContextProgressUpdate.of(
                            "context",
                            "complete",
                            "Code Files Selected"));
                    return ContextPreparationResult.builder()
                            .enabled(true)
                            .sanitizedMessages(List.of(new ContextMessage("user", ContextMessageRole.USER, "sanitized prompt", List.of())))
                            .contextBuffer("<boltArtifact id=\"code-content\" title=\"Code Content\" >...</boltArtifact>")
                            .annotationSnapshot(new ContextAnnotationSnapshot(
                                    new ChatContextSummary("summary text", "user"),
                                    new CodeContextBuffer(List.of("src/App.tsx"))))
                            .usage(ContextUsage.of(new LlmUsage(1, 2, 3), new LlmUsage(4, 5, 9)))
                            .build();
                });

        DefaultChatApplicationService service = new DefaultChatApplicationService(
                factory,
                contextPreparationApplicationService,
                llmCallApplicationService,
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new DefaultChatContinuationOrchestrator(),
                persistenceOrchestrator,
                chatRunRecorder,
                chatRunStateGateway,
                contextSnapshotRecorder,
                new DefaultChatUsageAccumulator(),
                new ChatExceptionMapper(),
                new ContextProperties(),
                false,
                Duration.ofMillis(300));
        ChatExecutionCommand command = ChatExecutionCommand.builder()
                .requestContext(new RequestContext("trace-context", "request-3", null, null, null, Map.of(), Map.of()))
                .providerName("OpenAI")
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o-mini"))
                .messages(List.of(new ChatMessage("user", ChatMessageRole.USER, "hello", List.of(), List.of(), List.of(), Map.of())))
                .contextOptimization(true)
                .workspaceFiles(new com.bolt.workbench.backend.modules.context.domain.WorkspaceFileMap(
                        Map.of("/home/project/src/App.tsx",
                                new com.bolt.workbench.backend.modules.context.domain.WorkspaceFile(
                                        new com.bolt.workbench.backend.modules.context.domain.WorkspaceFilePath("/home/project/src/App.tsx", "src/App.tsx"),
                                        com.bolt.workbench.backend.modules.context.domain.WorkspaceFileType.FILE,
                                        "console.log('hi')",
                                        false,
                                        null,
                                        null)),
                        Map.of("src/App.tsx",
                                new com.bolt.workbench.backend.modules.context.domain.WorkspaceFile(
                                        new com.bolt.workbench.backend.modules.context.domain.WorkspaceFilePath("/home/project/src/App.tsx", "src/App.tsx"),
                                        com.bolt.workbench.backend.modules.context.domain.WorkspaceFileType.FILE,
                                        "console.log('hi')",
                                        false,
                                        null,
                                        null))))
                .build();

        List<StreamEventDto> events = service.stream(command).collectList().block();

        assertEquals(13, events.size());
        assertEquals("summary", assertInstanceOf(ProgressEventDto.class, events.get(0)).getStage());
        assertEquals("summary", assertInstanceOf(ProgressEventDto.class, events.get(1)).getStage());
        assertEquals("context", assertInstanceOf(ProgressEventDto.class, events.get(2)).getStage());
        assertEquals("context", assertInstanceOf(ProgressEventDto.class, events.get(3)).getStage());
        assertEquals("chatSummary", assertInstanceOf(AnnotationEventDto.class, events.get(4)).getAnnotationType());
        assertEquals("codeContext", assertInstanceOf(AnnotationEventDto.class, events.get(5)).getAnnotationType());
        AnnotationEventDto beginMetadata = assertInstanceOf(AnnotationEventDto.class, events.get(6));
        assertEquals("chatRun", beginMetadata.getAnnotationType());
        assertEquals("3001", beginMetadata.getPayload().get("conversationId"));
        assertEquals("3003", beginMetadata.getPayload().get("runId"));
        assertEquals("4004", beginMetadata.getPayload().get("contextSnapshotId"));
        assertEquals("response", assertInstanceOf(ProgressEventDto.class, events.get(7)).getStage());
        assertEquals("reply", assertInstanceOf(TokenEventDto.class, events.get(8)).getToken());
        AnnotationEventDto completionMetadata = assertInstanceOf(AnnotationEventDto.class, events.get(9));
        assertEquals("chatRun", completionMetadata.getAnnotationType());
        assertEquals("3004", completionMetadata.getPayload().get("assistantMessageId"));
        assertEquals(27, assertInstanceOf(UsageEventDto.class, events.get(10)).getTotalTokens());
        assertEquals("response", assertInstanceOf(ProgressEventDto.class, events.get(11)).getStage());
        DoneEventDto done = assertInstanceOf(DoneEventDto.class, events.get(12));
        assertEquals("LENGTH", done.getFinishReason());
        assertEquals(27, done.getTotalTokens());

        ArgumentCaptor<LlmExecutionCommand> commandCaptor = ArgumentCaptor.forClass(LlmExecutionCommand.class);
        ArgumentCaptor<ContextPreparationCommand> contextCommandCaptor = ArgumentCaptor.forClass(ContextPreparationCommand.class);
        Mockito.verify(llmCallApplicationService)
                .prepareExecution(commandCaptor.capture(), Mockito.eq(ProviderRuntimeUseCase.CHAT_STREAM));
        Mockito.verify(contextPreparationApplicationService).prepare(contextCommandCaptor.capture(), any());
        assertEquals("<boltArtifact id=\"code-content\" title=\"Code Content\" >...</boltArtifact>",
                commandCaptor.getValue().getPrompt().getSystem());
        assertEquals("sanitized prompt", commandCaptor.getValue().getPrompt().getMessages().get(0).getContent());
        assertEquals(3003L, contextCommandCaptor.getValue().getRunId().asLong());
        assertEquals(3001L, contextCommandCaptor.getValue().getConversationId().asLong());
        assertEquals("3002", contextCommandCaptor.getValue().getRequestMessageId().getValue());
        assertEquals("trace-context", contextCommandCaptor.getValue().getTraceContext());
        assertEquals(0, contextCommandCaptor.getValue().getRuntimeOptions().size());
        ArgumentCaptor<ContextPreparationCommand> snapshotCommandCaptor = ArgumentCaptor.forClass(ContextPreparationCommand.class);
        Mockito.verify(contextSnapshotRecorder).record(snapshotCommandCaptor.capture(), any(), any(), any());
        assertEquals(3003L, snapshotCommandCaptor.getValue().getRunId().asLong());
        assertEquals(3001L, snapshotCommandCaptor.getValue().getConversationId().asLong());
        assertEquals("3002", snapshotCommandCaptor.getValue().getRequestMessageId().getValue());
        var order = Mockito.inOrder(chatRunRecorder, contextSnapshotRecorder);
        order.verify(chatRunRecorder).markContextPreparing(any());
        order.verify(contextSnapshotRecorder).record(any(), any(), any(), any());
        order.verify(chatRunRecorder).markContextPrepared(any(), org.mockito.ArgumentMatchers.eq(4004L));
        order.verify(chatRunRecorder).markStreaming(any());
    }

    /**
     * strict 记录模式下 snapshot 持久化失败应转为流内失败，且不能继续输出 done。
     */
    @Test
    void shouldFailRunWhenSnapshotPersistenceFailsInStrictMode() {
        FakeChatStreamFactory factory = new FakeChatStreamFactory(
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new ProjectActionStreamEventMapper());
        ContextPreparationApplicationService contextPreparationApplicationService = Mockito.mock(ContextPreparationApplicationService.class);
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        ChatPersistenceOrchestrator persistenceOrchestrator = Mockito.mock(ChatPersistenceOrchestrator.class);
        ChatRunRecorder chatRunRecorder = Mockito.mock(ChatRunRecorder.class);
        ChatRunStateGateway chatRunStateGateway = Mockito.mock(ChatRunStateGateway.class);
        ContextSnapshotRecorder contextSnapshotRecorder = Mockito.mock(ContextSnapshotRecorder.class);
        Mockito.when(chatRunStateGateway.tryAcquireLock(any())).thenReturn(true);
        Mockito.when(persistenceOrchestrator.begin(any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(5001L).build())
                .userMessage(ChatMessageRecord.builder().id(5002L).build())
                .run(ChatRunRecord.builder().id(5003L).build())
                .build());
        Mockito.when(contextPreparationApplicationService.prepare(any(), any()))
                .thenReturn(ContextPreparationResult.builder()
                        .enabled(true)
                        .sanitizedMessages(List.of(new ContextMessage("user", ContextMessageRole.USER, "hello", List.of())))
                        .contextBuffer("ctx")
                        .annotationSnapshot(new ContextAnnotationSnapshot(null, null))
                        .usage(ContextUsage.of(new LlmUsage(1, 1, 2), null))
                        .build());
        Mockito.when(contextSnapshotRecorder.record(any(), any(), any(), any()))
                .thenThrow(new IllegalStateException("snapshot down"));
        Mockito.when(persistenceOrchestrator.fail(any(), any(), any(), any()))
                .thenReturn(ChatPersistenceSession.builder()
                        .run(ChatRunRecord.builder().id(5003L).status(ChatRunStatus.FAILED.name()).build())
                        .build());

        ContextProperties contextProperties = new ContextProperties();
        contextProperties.getSnapshot().setRecordMode(ContextProperties.RecordMode.STRICT);
        DefaultChatApplicationService service = new DefaultChatApplicationService(
                factory,
                contextPreparationApplicationService,
                llmCallApplicationService,
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new DefaultChatContinuationOrchestrator(),
                persistenceOrchestrator,
                chatRunRecorder,
                chatRunStateGateway,
                contextSnapshotRecorder,
                new DefaultChatUsageAccumulator(),
                new ChatExceptionMapper(),
                contextProperties,
                false,
                Duration.ofMillis(300));
        ChatExecutionCommand command = ChatExecutionCommand.builder()
                .requestContext(new RequestContext("trace-strict", "request-strict", null, null, null, Map.of(), Map.of()))
                .providerName("OpenAI")
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o-mini"))
                .contextOptimization(true)
                .workspaceFiles(new com.bolt.workbench.backend.modules.context.domain.WorkspaceFileMap(
                        Map.of("/home/project/src/App.tsx",
                                new com.bolt.workbench.backend.modules.context.domain.WorkspaceFile(
                                        new com.bolt.workbench.backend.modules.context.domain.WorkspaceFilePath("/home/project/src/App.tsx", "src/App.tsx"),
                                        com.bolt.workbench.backend.modules.context.domain.WorkspaceFileType.FILE,
                                        "console.log('hi')",
                                        false,
                                        null,
                                        null)),
                        Map.of("src/App.tsx",
                                new com.bolt.workbench.backend.modules.context.domain.WorkspaceFile(
                                        new com.bolt.workbench.backend.modules.context.domain.WorkspaceFilePath("/home/project/src/App.tsx", "src/App.tsx"),
                                        com.bolt.workbench.backend.modules.context.domain.WorkspaceFileType.FILE,
                                        "console.log('hi')",
                                        false,
                                        null,
                                        null))))
                .build();

        IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> service.stream(command).collectList().block());
        assertEquals("snapshot down", thrown.getMessage());
        Mockito.verify(persistenceOrchestrator).fail(any(), any(), any(), any());
        Mockito.verifyNoInteractions(llmCallApplicationService);
    }

    /**
     * 流式 preflight 失败必须直接冒泡，避免先发 started 事件后才暴露缺凭证错误。
     */
    @Test
    void shouldBubblePreflightErrorBeforeAnyRealStreamEvent() {
        FakeChatStreamFactory factory = new FakeChatStreamFactory(
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new ProjectActionStreamEventMapper());
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        BizException error = new BizException("CREDENTIAL_NOT_FOUND", "Missing api key");
        ChatPersistenceOrchestrator persistenceOrchestrator = Mockito.mock(ChatPersistenceOrchestrator.class);
        Mockito.when(persistenceOrchestrator.begin(any())).thenThrow(error);

        DefaultChatApplicationService service = new DefaultChatApplicationService(
                factory,
                Mockito.mock(ContextPreparationApplicationService.class),
                llmCallApplicationService,
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new DefaultChatContinuationOrchestrator(),
                persistenceOrchestrator,
                Mockito.mock(ChatRunRecorder.class),
                Mockito.mock(ChatRunStateGateway.class),
                Mockito.mock(ContextSnapshotRecorder.class),
                new DefaultChatUsageAccumulator(),
                new ChatExceptionMapper(),
                new ContextProperties(),
                false,
                Duration.ofMillis(300));

        BizException thrown = assertThrows(
                BizException.class,
                () -> service.stream(ChatExecutionCommand.builder().build()).collectList().block());

        assertSame(error, thrown);
        Mockito.verifyNoInteractions(llmCallApplicationService);
    }

    /**
     * runtime resolver preflight 失败时应降级为兼容 error event，并避免 started 后再补发重试流。
     */
    @Test
    void shouldEmitCompatibleErrorEventWhenRuntimeResolutionFails() {
        FakeChatStreamFactory factory = new FakeChatStreamFactory(
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new ProjectActionStreamEventMapper());
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        ChatPersistenceOrchestrator persistenceOrchestrator = Mockito.mock(ChatPersistenceOrchestrator.class);
        Mockito.when(persistenceOrchestrator.begin(any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(5001L).build())
                .userMessage(ChatMessageRecord.builder().id(5002L).build())
                .run(ChatRunRecord.builder().id(5003L).build())
                .build());
        Mockito.when(persistenceOrchestrator.fail(any(), any(), any(), any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(5001L).build())
                .userMessage(ChatMessageRecord.builder().id(5002L).build())
                .run(ChatRunRecord.builder().id(5003L).status(ChatRunStatus.FAILED.name()).build())
                .build());
        Mockito.when(llmCallApplicationService.prepareExecution(any(LlmExecutionCommand.class), Mockito.eq(ProviderRuntimeUseCase.CHAT_STREAM)))
                .thenThrow(new BizException("CREDENTIAL_NOT_FOUND", "Missing api key"));

        DefaultChatApplicationService service = new DefaultChatApplicationService(
                factory,
                Mockito.mock(ContextPreparationApplicationService.class),
                llmCallApplicationService,
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new DefaultChatContinuationOrchestrator(),
                persistenceOrchestrator,
                Mockito.mock(ChatRunRecorder.class),
                Mockito.mock(ChatRunStateGateway.class),
                Mockito.mock(ContextSnapshotRecorder.class),
                new DefaultChatUsageAccumulator(),
                new ChatExceptionMapper(),
                new ContextProperties(),
                false,
                Duration.ofMillis(300));

        List<StreamEventDto> events = service.stream(ChatExecutionCommand.builder()
                        .requestContext(new RequestContext("trace-runtime", "request-runtime", null, null, null, Map.of(), Map.of()))
                        .providerName("OpenAI")
                        .modelSelection(new ModelSelection("OpenAI", "gpt-4o-mini"))
                        .build())
                .collectList()
                .block();

        assertEquals(2, events.size());
        AnnotationEventDto terminalMetadata = assertInstanceOf(AnnotationEventDto.class, events.get(0));
        assertEquals("chatRun", terminalMetadata.getAnnotationType());
        assertEquals("5003", terminalMetadata.getPayload().get("runId"));
        assertEquals("FAILED", terminalMetadata.getPayload().get("terminalStatus"));
        ErrorEventDto errorEvent = assertInstanceOf(ErrorEventDto.class, events.get(1));
        assertEquals("Invalid or missing API key", errorEvent.getMessage());
        Mockito.verify(llmCallApplicationService, Mockito.never()).streamPreparedExecution(any(), nullable(Consumer.class));
    }

    /**
     * started 后的真实流异常必须转成单个 error 事件，不能再把异常冒泡给全局 handler。
     */
    @Test
    void shouldEmitErrorEventWhenStreamingFailsAfterStarted() {
        FakeChatStreamFactory factory = new FakeChatStreamFactory(
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new ProjectActionStreamEventMapper());
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        IllegalStateException error = new IllegalStateException("provider timeout");
        stubPreparedExecution(llmCallApplicationService);
        Mockito.when(llmCallApplicationService.streamPreparedExecution(any(), nullable(Consumer.class)))
                .thenReturn(Flux.concat(Flux.just("partial"), Flux.error(error)));

        DefaultChatApplicationService service = new DefaultChatApplicationService(
                factory,
                Mockito.mock(ContextPreparationApplicationService.class),
                llmCallApplicationService,
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new DefaultChatContinuationOrchestrator(),
                Mockito.mock(ChatPersistenceOrchestrator.class),
                Mockito.mock(ChatRunRecorder.class),
                Mockito.mock(ChatRunStateGateway.class),
                Mockito.mock(ContextSnapshotRecorder.class),
                new DefaultChatUsageAccumulator(),
                new ChatExceptionMapper(),
                new ContextProperties(),
                false,
                Duration.ofMillis(300));

        List<StreamEventDto> events = service.stream(ChatExecutionCommand.builder()
                        .requestContext(new RequestContext("trace-error", "request-4", null, null, null, Map.of(), Map.of()))
                        .providerName("OpenAI")
                        .modelSelection(new ModelSelection("OpenAI", "gpt-4o-mini"))
                        .build())
                .collectList()
                .block();

        assertEquals(5, events.size());
        AnnotationEventDto beginMetadata = assertInstanceOf(AnnotationEventDto.class, events.get(0));
        assertEquals("chatRun", beginMetadata.getAnnotationType());
        assertEquals("response", assertInstanceOf(ProgressEventDto.class, events.get(1)).getStage());
        assertEquals("partial", assertInstanceOf(TokenEventDto.class, events.get(2)).getToken());
        AnnotationEventDto terminalMetadata = assertInstanceOf(AnnotationEventDto.class, events.get(3));
        assertEquals("chatRun", terminalMetadata.getAnnotationType());
        assertEquals("OpenAI", terminalMetadata.getPayload().get("provider"));
        assertEquals("TIMEOUT", terminalMetadata.getPayload().get("terminalStatus"));
        ErrorEventDto errorEvent = assertInstanceOf(ErrorEventDto.class, events.get(4));
        assertEquals("Request timed out", errorEvent.getMessage());
        Mockito.verify(llmCallApplicationService, Mockito.times(1))
                .streamPreparedExecution(any(), nullable(Consumer.class));
    }

    /**
     * 首段 length 且未超段数上限时，应在同一响应流中继续下一段并只发一次 done。
     */
    @Test
    void shouldContinueStreamingWhenFinishReasonIsLength() {
        FakeChatStreamFactory factory = new FakeChatStreamFactory(
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new ProjectActionStreamEventMapper());
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        Mockito.when(llmCallApplicationService.prepareExecution(any(LlmExecutionCommand.class), Mockito.eq(ProviderRuntimeUseCase.CHAT_STREAM)))
                .thenAnswer(invocation -> preparedExecution(invocation.getArgument(0)));
        Mockito.when(llmCallApplicationService.streamPreparedExecution(any(), nullable(Consumer.class)))
                .thenAnswer(invocation -> {
                    LlmCallApplicationService.PreparedExecution preparedExecution = invocation.getArgument(0);
                    Consumer<LlmTextResult> completionConsumer = invocation.getArgument(1);
                    LlmExecutionCommand llmCommand = LlmExecutionCommand.builder()
                            .prompt(preparedExecution.getPrompt())
                            .build();
                    String lastMessage = llmCommand.getPrompt().getMessages().get(llmCommand.getPrompt().getMessages().size() - 1).getContent();
                    if (lastMessage != null && lastMessage.contains(DefaultChatContinuationOrchestrator.CONTINUE_PROMPT)) {
                        completionConsumer.accept(LlmTextResult.builder()
                                .finishReason("STOP")
                                .usage(new LlmUsage(2, 4, 6))
                                .build());
                        return Flux.just("world");
                    }
                    completionConsumer.accept(LlmTextResult.builder()
                            .finishReason("LENGTH")
                            .usage(new LlmUsage(1, 3, 4))
                            .build());
                    return Flux.just("hello ");
                });

        DefaultChatApplicationService service = new DefaultChatApplicationService(
                factory,
                Mockito.mock(ContextPreparationApplicationService.class),
                llmCallApplicationService,
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new DefaultChatContinuationOrchestrator(),
                Mockito.mock(ChatPersistenceOrchestrator.class),
                Mockito.mock(ChatRunRecorder.class),
                Mockito.mock(ChatRunStateGateway.class),
                Mockito.mock(ContextSnapshotRecorder.class),
                new DefaultChatUsageAccumulator(),
                new ChatExceptionMapper(),
                new ContextProperties(),
                false,
                Duration.ofMillis(300));
        ChatExecutionCommand command = ChatExecutionCommand.builder()
                .requestContext(new RequestContext("trace-continuation", "request-5", null, null, null, Map.of(), Map.of()))
                .providerName("OpenAI")
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o-mini"))
                .providerConfig(new ProviderConfigRefDto("OpenAI", "default"))
                .requestBodyApiKeys(Map.of("OpenAI", "sk-test"))
                .enableContinuation(true)
                .maxResponseSegments(2)
                .continuationPolicy(new ChatContinuationPolicy(true, 2))
                .messages(List.of(new ChatMessage("user", ChatMessageRole.USER, "Say hello", List.of(), List.of(), List.of(), Map.of())))
                .build();

        List<StreamEventDto> events = service.stream(command).collectList().block();

        assertEquals(8, events.size());
        AnnotationEventDto beginMetadata = assertInstanceOf(AnnotationEventDto.class, events.get(0));
        assertEquals("chatRun", beginMetadata.getAnnotationType());
        assertEquals("response", assertInstanceOf(ProgressEventDto.class, events.get(1)).getStage());
        assertEquals("hello ", assertInstanceOf(TokenEventDto.class, events.get(2)).getToken());
        assertEquals("world", assertInstanceOf(TokenEventDto.class, events.get(3)).getToken());
        AnnotationEventDto completionMetadata = assertInstanceOf(AnnotationEventDto.class, events.get(4));
        assertEquals("chatRun", completionMetadata.getAnnotationType());
        assertEquals("STOP", completionMetadata.getPayload().get("finishReason"));
        UsageEventDto usage = assertInstanceOf(UsageEventDto.class, events.get(5));
        assertEquals(3, usage.getInputTokens());
        assertEquals(7, usage.getOutputTokens());
        assertEquals(10, usage.getTotalTokens());
        assertEquals("complete", assertInstanceOf(ProgressEventDto.class, events.get(6)).getStatus());
        DoneEventDto done = assertInstanceOf(DoneEventDto.class, events.get(7));
        assertEquals("STOP", done.getFinishReason());
        assertEquals(10, done.getTotalTokens());
        assertEquals(1L, events.stream().filter(DoneEventDto.class::isInstance).count());

        ArgumentCaptor<LlmExecutionCommand> commandCaptor = ArgumentCaptor.forClass(LlmExecutionCommand.class);
        Mockito.verify(llmCallApplicationService, Mockito.times(2))
                .prepareExecution(commandCaptor.capture(), Mockito.eq(ProviderRuntimeUseCase.CHAT_STREAM));
        List<LlmExecutionCommand> llmCommands = commandCaptor.getAllValues();
        assertEquals("Say hello", llmCommands.get(0).getPrompt().getMessages().get(0).getContent());
        assertEquals("hello ", llmCommands.get(1).getPrompt().getMessages().get(1).getContent());
        assertEquals(
                "[Model: gpt-4o-mini]\n\n[Provider: OpenAI]\n\n" + DefaultChatContinuationOrchestrator.CONTINUE_PROMPT,
                llmCommands.get(1).getPrompt().getMessages().get(2).getContent());
    }

    /**
     * 连续 length 且达到最大段数后，应受控输出 error 而不是重复 done 或无限续写。
     */
    @Test
    void shouldEmitControlledErrorWhenContinuationExceedsMaxSegments() {
        FakeChatStreamFactory factory = new FakeChatStreamFactory(
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new ProjectActionStreamEventMapper());
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        stubPreparedExecution(llmCallApplicationService);
        Mockito.when(llmCallApplicationService.streamPreparedExecution(any(), nullable(Consumer.class)))
                .thenAnswer(invocation -> {
                    Consumer<LlmTextResult> completionConsumer = invocation.getArgument(1);
                    completionConsumer.accept(LlmTextResult.builder()
                            .finishReason("LENGTH")
                            .usage(new LlmUsage(1, 1, 2))
                            .build());
                    return Flux.just("part");
                });

        DefaultChatApplicationService service = new DefaultChatApplicationService(
                factory,
                Mockito.mock(ContextPreparationApplicationService.class),
                llmCallApplicationService,
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new DefaultChatContinuationOrchestrator(),
                Mockito.mock(ChatPersistenceOrchestrator.class),
                Mockito.mock(ChatRunRecorder.class),
                Mockito.mock(ChatRunStateGateway.class),
                Mockito.mock(ContextSnapshotRecorder.class),
                new DefaultChatUsageAccumulator(),
                new ChatExceptionMapper(),
                new ContextProperties(),
                false,
                Duration.ofMillis(300));
        ChatExecutionCommand command = ChatExecutionCommand.builder()
                .requestContext(new RequestContext("trace-limit", "request-6", null, null, null, Map.of(), Map.of()))
                .providerName("OpenAI")
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o-mini"))
                .enableContinuation(true)
                .maxResponseSegments(2)
                .continuationPolicy(new ChatContinuationPolicy(true, 2))
                .messages(List.of(new ChatMessage("user", ChatMessageRole.USER, "Long reply", List.of(), List.of(), List.of(), Map.of())))
                .build();

        List<StreamEventDto> events = service.stream(command).collectList().block();

        assertEquals(6, events.size());
        AnnotationEventDto beginMetadata = assertInstanceOf(AnnotationEventDto.class, events.get(0));
        assertEquals("chatRun", beginMetadata.getAnnotationType());
        assertEquals("response", assertInstanceOf(ProgressEventDto.class, events.get(1)).getStage());
        assertEquals("part", assertInstanceOf(TokenEventDto.class, events.get(2)).getToken());
        assertEquals("part", assertInstanceOf(TokenEventDto.class, events.get(3)).getToken());
        AnnotationEventDto terminalMetadata = assertInstanceOf(AnnotationEventDto.class, events.get(4));
        assertEquals("chatRun", terminalMetadata.getAnnotationType());
        assertEquals("FAILED", terminalMetadata.getPayload().get("terminalStatus"));
        ErrorEventDto errorEvent = assertInstanceOf(ErrorEventDto.class, events.get(5));
        assertEquals("Cannot continue message: Maximum segments reached", errorEvent.getMessage());
        assertEquals(0L, events.stream().filter(DoneEventDto.class::isInstance).count());
    }

    /**
     * T09：模拟用户取消 flag 后应输出取消 metadata、error 事件并清理运行态。
     */
    @Test
    void shouldEmitCancellationMetadataAndReleaseRunStateWhenCancelled() {
        FakeChatStreamFactory factory = new FakeChatStreamFactory(
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new ProjectActionStreamEventMapper());
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        ChatPersistenceOrchestrator persistenceOrchestrator = Mockito.mock(ChatPersistenceOrchestrator.class);
        ChatRunStateGateway chatRunStateGateway = Mockito.mock(ChatRunStateGateway.class);
        Mockito.when(chatRunStateGateway.tryAcquireLock("4003")).thenReturn(true);
        Mockito.when(chatRunStateGateway.isCancelled("4003")).thenReturn(true);
        Mockito.when(persistenceOrchestrator.begin(any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(4001L).build())
                .userMessage(ChatMessageRecord.builder().id(4002L).build())
                .run(ChatRunRecord.builder().id(4003L).build())
                .build());
        Mockito.when(persistenceOrchestrator.cancel(any(), any(), any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(4001L).build())
                .userMessage(ChatMessageRecord.builder().id(4002L).build())
                .assistantMessage(ChatMessageRecord.builder().id(4004L).build())
                .run(ChatRunRecord.builder()
                        .id(4003L)
                        .assistantMessageId(4004L)
                        .status(ChatRunStatus.CANCELLED.name())
                        .build())
                .build());
        stubPreparedExecution(llmCallApplicationService);
        Mockito.when(llmCallApplicationService.streamPreparedExecution(any(), nullable(Consumer.class)))
                .thenReturn(Flux.never());

        DefaultChatApplicationService service = new DefaultChatApplicationService(
                factory,
                Mockito.mock(ContextPreparationApplicationService.class),
                llmCallApplicationService,
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new DefaultChatContinuationOrchestrator(),
                persistenceOrchestrator,
                Mockito.mock(ChatRunRecorder.class),
                chatRunStateGateway,
                Mockito.mock(ContextSnapshotRecorder.class),
                new DefaultChatUsageAccumulator(),
                new ChatExceptionMapper(),
                new ContextProperties(),
                false,
                Duration.ofMillis(1));

        List<StreamEventDto> events = service.stream(ChatExecutionCommand.builder()
                        .requestContext(new RequestContext("trace-cancel", "request-cancel", null, null, null, Map.of(), Map.of()))
                        .providerName("OpenAI")
                        .modelSelection(new ModelSelection("OpenAI", "gpt-4o-mini"))
                        .build())
                .collectList()
                .block(Duration.ofSeconds(2));

        assertEquals(4, events.size());
        AnnotationEventDto beginMetadata = assertInstanceOf(AnnotationEventDto.class, events.get(0));
        assertEquals("chatRun", beginMetadata.getAnnotationType());
        assertEquals("4001", beginMetadata.getPayload().get("conversationId"));
        assertEquals("4003", beginMetadata.getPayload().get("runId"));
        assertEquals("4002", beginMetadata.getPayload().get("requestMessageId"));
        assertEquals("response", assertInstanceOf(ProgressEventDto.class, events.get(1)).getStage());
        AnnotationEventDto terminalMetadata = assertInstanceOf(AnnotationEventDto.class, events.get(2));
        assertEquals("chatRun", terminalMetadata.getAnnotationType());
        assertEquals("CANCELLED", terminalMetadata.getPayload().get("terminalStatus"));
        assertEquals("4004", terminalMetadata.getPayload().get("assistantMessageId"));
        ErrorEventDto errorEvent = assertInstanceOf(ErrorEventDto.class, events.get(3));
        assertEquals("Chat run cancelled", errorEvent.getMessage());
        Mockito.verify(persistenceOrchestrator).cancel(any(), any(), any());
        Mockito.verify(chatRunStateGateway).releaseLock("4003");
    }

    /**
     * 完成态事务失败时不得继续输出 complete/done 伪造成已完成。
     */
    @Test
    void shouldEmitErrorWhenCompletionPersistenceFailsBeforeDone() {
        FakeChatStreamFactory factory = new FakeChatStreamFactory(
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new ProjectActionStreamEventMapper());
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        ChatRunRecorder chatRunRecorder = Mockito.mock(ChatRunRecorder.class);
        ChatPersistenceOrchestrator persistenceOrchestrator = Mockito.mock(ChatPersistenceOrchestrator.class);
        stubPreparedExecution(llmCallApplicationService);
        Mockito.when(llmCallApplicationService.streamPreparedExecution(any(), nullable(Consumer.class)))
                .thenAnswer(invocation -> {
                    Consumer<LlmTextResult> completionConsumer = invocation.getArgument(1);
                    completionConsumer.accept(LlmTextResult.builder()
                            .finishReason("STOP")
                            .usage(new LlmUsage(1, 2, 3))
                            .build());
                    return Flux.just("ok");
                });
        Mockito.doThrow(new IllegalStateException("db down")).when(persistenceOrchestrator).complete(any(), any(), any());

        DefaultChatApplicationService service = new DefaultChatApplicationService(
                factory,
                Mockito.mock(ContextPreparationApplicationService.class),
                llmCallApplicationService,
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new DefaultChatContinuationOrchestrator(),
                persistenceOrchestrator,
                chatRunRecorder,
                Mockito.mock(ChatRunStateGateway.class),
                Mockito.mock(ContextSnapshotRecorder.class),
                new DefaultChatUsageAccumulator(),
                new ChatExceptionMapper(),
                new ContextProperties(),
                false,
                Duration.ofMillis(300));

        List<StreamEventDto> events = service.stream(ChatExecutionCommand.builder()
                        .requestContext(new RequestContext("trace-persist", "request-7", null, null, null, Map.of(), Map.of()))
                        .providerName("OpenAI")
                        .modelSelection(new ModelSelection("OpenAI", "gpt-4o-mini"))
                        .build())
                .collectList()
                .block();

        assertEquals(5, events.size());
        AnnotationEventDto beginMetadata = assertInstanceOf(AnnotationEventDto.class, events.get(0));
        assertEquals("chatRun", beginMetadata.getAnnotationType());
        assertEquals("response", assertInstanceOf(ProgressEventDto.class, events.get(1)).getStage());
        assertEquals("ok", assertInstanceOf(TokenEventDto.class, events.get(2)).getToken());
        AnnotationEventDto terminalMetadata = assertInstanceOf(AnnotationEventDto.class, events.get(3));
        assertEquals("chatRun", terminalMetadata.getAnnotationType());
        assertEquals("FAILED", terminalMetadata.getPayload().get("terminalStatus"));
        assertInstanceOf(ErrorEventDto.class, events.get(4));
        assertEquals(0L, events.stream().filter(DoneEventDto.class::isInstance).count());
        assertEquals(0L, events.stream()
                .filter(ProgressEventDto.class::isInstance)
                .map(ProgressEventDto.class::cast)
                .filter(event -> "complete".equals(event.getStatus()))
                .count());
    }

    /**
     * 统一把 CHAT_STREAM preflight 桩接到带 runtime metadata 的 PreparedExecution，避免测试重复拼装。
     */
    private void stubPreparedExecution(LlmCallApplicationService llmCallApplicationService) {
        Mockito.when(llmCallApplicationService.prepareExecution(any(LlmExecutionCommand.class), Mockito.eq(ProviderRuntimeUseCase.CHAT_STREAM)))
                .thenAnswer(invocation -> preparedExecution(invocation.getArgument(0)));
    }

    /**
     * 为 chat 测试构造最小 runtime profile，只暴露 provider/model/profile/source 等安全摘要。
     */
    private LlmCallApplicationService.PreparedExecution preparedExecution(LlmExecutionCommand command) {
        String provider = command == null || command.getModelSelection() == null ? "unknown" : command.getModelSelection().getProvider();
        String model = command == null || command.getModelSelection() == null ? "unknown" : command.getModelSelection().getModel();
        ProviderCredentialRef credentialRef = ProviderCredentialRef.builder()
                .referenceId("profile-chat-stream")
                .credentialSource(CredentialSource.LEGACY_COOKIE)
                .secretHint("sk-...1234")
                .legacy(true)
                .build();
        ProviderRuntimeProfile runtimeProfile = ProviderRuntimeProfile.builder()
                .provider(provider)
                .model(model)
                .profileId(ProviderProfileId.of("profile-chat-stream"))
                .resolvedScope(ProviderConfigScope.LEGACY)
                .endpoint(ProviderEndpoint.builder().baseUrl("https://legacy.example.com/v1").build())
                .credentialRef(credentialRef)
                .capability(ModelCapabilityProfile.builder()
                        .provider(provider)
                        .model(model)
                        .streaming(CapabilitySupport.SUPPORTED)
                        .build())
                .resolutionTrace(ProviderResolutionTrace.builder()
                        .credentialSource(CredentialSource.LEGACY_COOKIE)
                        .credentialRefId("profile-chat-stream")
                        .secretHint("sk-...1234")
                        .resolvedScope(ProviderConfigScope.LEGACY)
                        .legacyUsed(true)
                        .build())
                .build();
        return LlmCallApplicationService.PreparedExecution.builder()
                .prompt(command == null ? null : command.getPrompt())
                .options(command == null ? null : command.getOptions())
                .bridge(LlmCallApplicationService.ResolvedModelBridge.builder()
                        .modelSelection(command == null ? null : command.getModelSelection())
                        .runtimeProfile(runtimeProfile)
                        .build())
                .build();
    }

    /**
     * T07 第三阶段子阶段 B：闸门开启且 ModelCapability=SUPPORTED 时，主链路必须把 MINIMAL_SET
     * 映射后的 ToolSpecification 与 nativeToolMode=true 写回 LlmExecutionOptions，供 LangChain4j toRequest 透传。
     */
    @Test
    void shouldWireNativeToolSpecificationsWhenGateEnabled() {
        FakeChatStreamFactory factory = new FakeChatStreamFactory(
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new ProjectActionStreamEventMapper());
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        ChatPersistenceOrchestrator persistenceOrchestrator = Mockito.mock(ChatPersistenceOrchestrator.class);
        ChatRunRecorder chatRunRecorder = Mockito.mock(ChatRunRecorder.class);
        ChatRunStateGateway chatRunStateGateway = Mockito.mock(ChatRunStateGateway.class);
        Mockito.when(chatRunStateGateway.tryAcquireLock(any())).thenReturn(true);
        Mockito.when(persistenceOrchestrator.begin(any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(7001L).build())
                .userMessage(ChatMessageRecord.builder().id(7002L).build())
                .run(ChatRunRecord.builder().id(7003L).build())
                .build());
        Mockito.when(persistenceOrchestrator.complete(any(), any(), any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(7001L).build())
                .userMessage(ChatMessageRecord.builder().id(7002L).build())
                .assistantMessage(ChatMessageRecord.builder().id(7004L).build())
                .run(ChatRunRecord.builder().id(7003L).assistantMessageId(7004L).build())
                .build());
        Mockito.when(llmCallApplicationService.prepareExecution(any(LlmExecutionCommand.class), Mockito.eq(ProviderRuntimeUseCase.CHAT_STREAM)))
                .thenAnswer(invocation -> preparedExecutionWithToolCalling(invocation.getArgument(0)));
        Mockito.when(llmCallApplicationService.streamPreparedExecution(any(), nullable(Consumer.class), any()))
                .thenAnswer(invocation -> {
                    Consumer<LlmTextResult> completionConsumer = invocation.getArgument(1);
                    Consumer<NativeToolCallEvent> toolCallConsumer = invocation.getArgument(2);
                    toolCallConsumer.accept(new NativeToolCallEvent(
                            "call-1",
                            ProjectActionToolDescriptors.PROJECT_WRITE_FILE,
                            "{\"schemaVersion\":\"project-action.v1\",\"filePath\":\"src/App.tsx\",\"operation\":\"write\",\"content\":\"ok\"}"));
                    completionConsumer.accept(LlmTextResult.builder()
                            .finishReason("STOP")
                            .usage(new LlmUsage(1, 2, 3))
                            .build());
                    return Flux.just("ok");
                });

        DefaultChatApplicationService service = new DefaultChatApplicationService(
                factory,
                Mockito.mock(ContextPreparationApplicationService.class),
                llmCallApplicationService,
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new DefaultChatContinuationOrchestrator(),
                persistenceOrchestrator,
                chatRunRecorder,
                chatRunStateGateway,
                Mockito.mock(ContextSnapshotRecorder.class),
                new DefaultChatUsageAccumulator(),
                new ChatExceptionMapper(),
                new ContextProperties(),
                false,
                Duration.ofMillis(300));

        // 注入 native tool 灰度闸门 + ToolSpecification 适配器。
        ChatNativeToolGate gate = Mockito.mock(ChatNativeToolGate.class);
        Mockito.when(gate.select(any(ModelCapabilityProfile.class)))
                .thenReturn(ChatNativeToolSelection.enabled(ProjectActionToolDescriptors.MINIMAL_SET));
        service.setChatNativeToolGate(gate);
        service.setProjectActionToolSpecificationMapper(
                new ProjectActionToolSpecificationMapper(new com.fasterxml.jackson.databind.ObjectMapper()));
        service.setNativeProjectActionEmitter(new NativeProjectActionEmitter(
                new NativeToolCallAdapter(
                        new com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionValidator(),
                        new ProjectActionStreamEventMapper(),
                        new com.fasterxml.jackson.databind.ObjectMapper()),
                new ProjectActionStreamEventMapper(),
                new com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionValidator(),
                new com.fasterxml.jackson.databind.ObjectMapper()));

        ChatExecutionCommand command = ChatExecutionCommand.builder()
                .requestContext(new RequestContext("trace-native", "request-native", null, null, null, Map.of(), Map.of()))
                .providerName("OpenAI")
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o-mini"))
                .providerConfig(new ProviderConfigRefDto("OpenAI", "default"))
                .requestBodyApiKeys(Map.of("OpenAI", "sk-test"))
                .chatMode(new com.bolt.workbench.backend.modules.chat.domain.mode.ChatMode("build"))
                .messages(List.of(new ChatMessage("user", ChatMessageRole.USER, "hi", List.of(), List.of(), List.of(), Map.of())))
                .build();

        List<StreamEventDto> events = service.stream(command).collectList().block();

        ArgumentCaptor<LlmCallApplicationService.PreparedExecution> captor =
                ArgumentCaptor.forClass(LlmCallApplicationService.PreparedExecution.class);
        Mockito.verify(llmCallApplicationService).streamPreparedExecution(captor.capture(), nullable(Consumer.class), any());
        LlmCallApplicationService.PreparedExecution prepared = captor.getValue();
        assertEquals(3, prepared.getOptions().getToolSpecifications().size());
        assertEquals(true, prepared.getOptions().nativeToolModeEnabled());
        assertEquals(5L, events.stream().filter(ProjectActionEventDto.class::isInstance).count());
    }

    /**
     * T07 Block 7：syncNativeToolModeToState 仅在 options.nativeToolModeEnabled=true 时置位，
     * legacy 路径与 null 守卫都应保持 state.nativeToolModeEnabled=false。
     */
    @Test
    void shouldSyncNativeToolModeToExecutionStateWhenEnabled() {
        ChatExecutionState enabledState = ChatExecutionState.builder().build();
        LlmExecutionOptions enabledOptions = LlmExecutionOptions.builder().nativeToolMode(true).build();
        boolean enabledResult = DefaultChatApplicationService.syncNativeToolModeToState(enabledState, enabledOptions);
        assertEquals(true, enabledResult);
        assertEquals(true, enabledState.isNativeToolModeEnabled());

        ChatExecutionState legacyState = ChatExecutionState.builder().build();
        LlmExecutionOptions legacyOptions = LlmExecutionOptions.builder().build();
        boolean legacyResult = DefaultChatApplicationService.syncNativeToolModeToState(legacyState, legacyOptions);
        assertEquals(false, legacyResult);
        assertEquals(false, legacyState.isNativeToolModeEnabled());

        ChatExecutionState nullStateGuard = ChatExecutionState.builder().build();
        boolean nullOptionsResult = DefaultChatApplicationService.syncNativeToolModeToState(nullStateGuard, null);
        assertEquals(false, nullOptionsResult);
        assertEquals(false, nullStateGuard.isNativeToolModeEnabled());
    }

    /**
     * T07：在标准 preparedExecution 上叠加 toolCalling=SUPPORTED，以便闸门走 native 路径。
     */
    private LlmCallApplicationService.PreparedExecution preparedExecutionWithToolCalling(LlmExecutionCommand command) {
        String provider = command == null || command.getModelSelection() == null ? "unknown" : command.getModelSelection().getProvider();
        String model = command == null || command.getModelSelection() == null ? "unknown" : command.getModelSelection().getModel();
        ProviderCredentialRef credentialRef = ProviderCredentialRef.builder()
                .referenceId("profile-chat-stream")
                .credentialSource(CredentialSource.LEGACY_COOKIE)
                .secretHint("sk-...1234")
                .legacy(true)
                .build();
        ProviderRuntimeProfile runtimeProfile = ProviderRuntimeProfile.builder()
                .provider(provider)
                .model(model)
                .profileId(ProviderProfileId.of("profile-chat-stream"))
                .resolvedScope(ProviderConfigScope.LEGACY)
                .endpoint(ProviderEndpoint.builder().baseUrl("https://legacy.example.com/v1").build())
                .credentialRef(credentialRef)
                .capability(ModelCapabilityProfile.builder()
                        .provider(provider)
                        .model(model)
                        .streaming(CapabilitySupport.SUPPORTED)
                        .toolCalling(CapabilitySupport.SUPPORTED)
                        .build())
                .resolutionTrace(ProviderResolutionTrace.builder()
                        .credentialSource(CredentialSource.LEGACY_COOKIE)
                        .credentialRefId("profile-chat-stream")
                        .secretHint("sk-...1234")
                        .resolvedScope(ProviderConfigScope.LEGACY)
                        .legacyUsed(true)
                        .build())
                .build();
        return LlmCallApplicationService.PreparedExecution.builder()
                .prompt(command == null ? null : command.getPrompt())
                .options(command == null ? null : command.getOptions())
                .bridge(LlmCallApplicationService.ResolvedModelBridge.builder()
                        .modelSelection(command == null ? null : command.getModelSelection())
                        .runtimeProfile(runtimeProfile)
                        .build())
                .build();
    }

}
