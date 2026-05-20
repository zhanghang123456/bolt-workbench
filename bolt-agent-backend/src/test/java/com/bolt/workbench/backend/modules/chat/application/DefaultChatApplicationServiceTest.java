package com.bolt.workbench.backend.modules.chat.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
import com.bolt.workbench.backend.modules.chat.application.projectaction.ChatProjectActionStreamEmitter;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ChatProjectActionStreamEmitterFactory;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionStreamEventMapper;
import com.bolt.workbench.backend.modules.chat.application.state.ChatRunStateGateway;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.application.tool.ChatNativeToolGate;
import com.bolt.workbench.backend.modules.chat.application.tool.ChatNativeToolSelection;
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
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import reactor.core.publisher.Flux;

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

        // legacy <boltArtifact> token + ProjectAction v1 事件必须严格并存，不允许折重拼并。
        assertEquals(13, events.size());
        ProgressEventDto started = assertInstanceOf(ProgressEventDto.class, events.get(0));
        assertEquals("response", started.getStage());
        assertEquals("in-progress", started.getStatus());
        assertEquals(5, started.getOrder());
        assertEquals("Generating Response", started.getMessage());
        assertEquals("<boltArtifact id=\"fake-artifact\" title=\"Fake Replay\">",
                assertInstanceOf(TokenEventDto.class, events.get(1)).getToken());
        assertEquals("<boltAction type=\"file\" filePath=\"src/App.tsx\">",
                assertInstanceOf(TokenEventDto.class, events.get(2)).getToken());
        assertEquals("Fake protocol replay content", assertInstanceOf(TokenEventDto.class, events.get(3)).getToken());
        assertEquals("</boltAction></boltArtifact>", assertInstanceOf(TokenEventDto.class, events.get(4)).getToken());
        ProjectActionEventDto artifactOpen = assertInstanceOf(ProjectActionEventDto.class, events.get(5));
        assertEquals("artifact.open", artifactOpen.getEvent());
        assertEquals("fake-run", artifactOpen.getRunId());
        assertEquals("fake-artifact", artifactOpen.getArtifactId());
        assertEquals(1, artifactOpen.getSequence());
        assertEquals("Fake Replay", artifactOpen.getPayload().get("title"));
        ProjectActionEventDto fileOpen = assertInstanceOf(ProjectActionEventDto.class, events.get(6));
        assertEquals("file.open", fileOpen.getEvent());
        assertEquals("fake-action", fileOpen.getActionId());
        assertEquals(2, fileOpen.getSequence());
        assertEquals("src/App.tsx", fileOpen.getPayload().get("filePath"));
        assertEquals("write", fileOpen.getPayload().get("operation"));
        ProjectActionEventDto fileDelta = assertInstanceOf(ProjectActionEventDto.class, events.get(7));
        assertEquals("file.delta", fileDelta.getEvent());
        assertEquals(3, fileDelta.getSequence());
        assertEquals("Fake protocol replay content", fileDelta.getPayload().get("contentDelta"));
        ProjectActionEventDto fileClose = assertInstanceOf(ProjectActionEventDto.class, events.get(8));
        assertEquals("file.close", fileClose.getEvent());
        assertEquals(4, fileClose.getSequence());
        assertEquals(28L, ((Number) fileClose.getPayload().get("byteLength")).longValue());
        ProjectActionEventDto artifactClose = assertInstanceOf(ProjectActionEventDto.class, events.get(9));
        assertEquals("artifact.close", artifactClose.getEvent());
        assertEquals(5, artifactClose.getSequence());
        UsageEventDto usage = assertInstanceOf(UsageEventDto.class, events.get(10));
        assertEquals(24, usage.getInputTokens());
        assertEquals(42, usage.getOutputTokens());
        assertEquals(66, usage.getTotalTokens());
        ProgressEventDto completed = assertInstanceOf(ProgressEventDto.class, events.get(11));
        assertEquals("complete", completed.getStatus());
        assertEquals(6, completed.getOrder());
        DoneEventDto done = assertInstanceOf(DoneEventDto.class, events.get(12));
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
        assertEquals("true", beginMetadata.getPayload().get("legacyUsed"));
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
     * T05：注入 ChatProjectActionStreamEmitterFactory 后，真实模式 token 流后应追加 emit 产出的 ProjectAction 事件，
     * 并在 success tail 之前补发 closeOpenArtifacts 事件；factory.create 必须接收 traceId/runId/chatMode 三件套。
     */
    @Test
    void shouldEmitProjectActionEventsWhenFactoryEnabledInBuildMode() {
        FakeChatStreamFactory fakeStreamFactory = new FakeChatStreamFactory(
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new ProjectActionStreamEventMapper());
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        ChatPersistenceOrchestrator persistenceOrchestrator = Mockito.mock(ChatPersistenceOrchestrator.class);
        ChatRunRecorder chatRunRecorder = Mockito.mock(ChatRunRecorder.class);
        ChatRunStateGateway chatRunStateGateway = Mockito.mock(ChatRunStateGateway.class);
        Mockito.when(chatRunStateGateway.tryAcquireLock(any())).thenReturn(true);
        Mockito.when(persistenceOrchestrator.begin(any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(1101L).build())
                .userMessage(ChatMessageRecord.builder().id(1102L).build())
                .run(ChatRunRecord.builder().id(2102L).build())
                .build());
        Mockito.when(persistenceOrchestrator.complete(any(), any(), any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(1101L).build())
                .userMessage(ChatMessageRecord.builder().id(1102L).build())
                .assistantMessage(ChatMessageRecord.builder().id(1103L).build())
                .run(ChatRunRecord.builder().id(2102L).assistantMessageId(1103L).build())
                .build());
        stubPreparedExecution(llmCallApplicationService);
        Mockito.when(llmCallApplicationService.streamPreparedExecution(any(), nullable(Consumer.class)))
                .thenAnswer(invocation -> {
                    Consumer<LlmTextResult> completionConsumer = invocation.getArgument(1);
                    completionConsumer.accept(LlmTextResult.builder()
                            .finishReason("STOP")
                            .usage(new LlmUsage(2, 4, 6))
                            .build());
                    return Flux.just("hel", "lo");
                });

        ProjectActionEventDto emittedEvent = new ProjectActionEventDto(
                "trace-pa",
                java.time.Instant.parse("2025-01-01T00:00:00Z"),
                "2102",
                "artifact-1",
                "action-1",
                1,
                "file.open",
                Map.of());
        ProjectActionEventDto closeEvent = new ProjectActionEventDto(
                "trace-pa",
                java.time.Instant.parse("2025-01-01T00:00:01Z"),
                "2102",
                "artifact-1",
                null,
                2,
                "artifact.close",
                Map.of());
        ChatProjectActionStreamEmitter emitter = Mockito.mock(ChatProjectActionStreamEmitter.class);
        Mockito.when(emitter.emit(any())).thenReturn(List.of(emittedEvent));
        Mockito.when(emitter.closeOpenArtifacts()).thenReturn(List.of(closeEvent));
        ChatProjectActionStreamEmitterFactory emitterFactory = Mockito.mock(ChatProjectActionStreamEmitterFactory.class);
        Mockito.when(emitterFactory.create(any(), any(), any())).thenReturn(emitter);

        DefaultChatApplicationService service = new DefaultChatApplicationService(
                fakeStreamFactory,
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
                Duration.ofMillis(300),
                emitterFactory);
        ChatExecutionCommand command = ChatExecutionCommand.builder()
                .requestContext(new RequestContext("trace-pa", "request-pa", null, null, null, Map.of(), Map.of()))
                .providerName("OpenAI")
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o-mini"))
                .providerConfig(new ProviderConfigRefDto("OpenAI", "default"))
                .requestBodyApiKeys(Map.of("OpenAI", "sk-test"))
                .chatMode(new com.bolt.workbench.backend.modules.chat.domain.mode.ChatMode("build"))
                .messages(List.of(new ChatMessage("user", ChatMessageRole.USER, "hello", List.of(), List.of(), List.of(), Map.of())))
                .build();

        List<StreamEventDto> events = service.stream(command).collectList().block();

        ArgumentCaptor<String> traceCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> runIdCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> modeCaptor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(emitterFactory).create(traceCaptor.capture(), runIdCaptor.capture(), modeCaptor.capture());
        assertEquals("trace-pa", traceCaptor.getValue());
        assertEquals("2102", runIdCaptor.getValue());
        assertEquals("build", modeCaptor.getValue());

        Mockito.verify(emitter).emit(any());
        Mockito.verify(emitter).closeOpenArtifacts();

        List<ProjectActionEventDto> projectActionEvents = events.stream()
                .filter(ProjectActionEventDto.class::isInstance)
                .map(ProjectActionEventDto.class::cast)
                .toList();
        assertEquals(2, projectActionEvents.size());
        assertSame(emittedEvent, projectActionEvents.get(0));
        assertSame(closeEvent, projectActionEvents.get(1));

        int closeIndex = events.indexOf(closeEvent);
        int completionAnnotationIndex = -1;
        for (int i = 0; i < events.size(); i++) {
            if (events.get(i) instanceof AnnotationEventDto annotation
                    && "chatRun".equals(annotation.getAnnotationType())
                    && annotation.getPayload().get("assistantMessageId") != null) {
                completionAnnotationIndex = i;
                break;
            }
        }
        assertEquals(true, closeIndex >= 0 && completionAnnotationIndex >= 0 && closeIndex < completionAnnotationIndex);
    }

    /**
     * T05：discuss 模式下 chatMode 必须原样透传给 factory；即使 emitter 退化为 disabled，流中也不能出现 ProjectAction 事件。
     */
    @Test
    void shouldPassDiscussChatModeToProjectActionFactory() {
        FakeChatStreamFactory fakeStreamFactory = new FakeChatStreamFactory(
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new ProjectActionStreamEventMapper());
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        ChatPersistenceOrchestrator persistenceOrchestrator = Mockito.mock(ChatPersistenceOrchestrator.class);
        ChatRunRecorder chatRunRecorder = Mockito.mock(ChatRunRecorder.class);
        ChatRunStateGateway chatRunStateGateway = Mockito.mock(ChatRunStateGateway.class);
        Mockito.when(chatRunStateGateway.tryAcquireLock(any())).thenReturn(true);
        Mockito.when(persistenceOrchestrator.begin(any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(1201L).build())
                .userMessage(ChatMessageRecord.builder().id(1202L).build())
                .run(ChatRunRecord.builder().id(2202L).build())
                .build());
        Mockito.when(persistenceOrchestrator.complete(any(), any(), any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(1201L).build())
                .userMessage(ChatMessageRecord.builder().id(1202L).build())
                .assistantMessage(ChatMessageRecord.builder().id(1203L).build())
                .run(ChatRunRecord.builder().id(2202L).assistantMessageId(1203L).build())
                .build());
        stubPreparedExecution(llmCallApplicationService);
        Mockito.when(llmCallApplicationService.streamPreparedExecution(any(), nullable(Consumer.class)))
                .thenAnswer(invocation -> {
                    Consumer<LlmTextResult> completionConsumer = invocation.getArgument(1);
                    completionConsumer.accept(LlmTextResult.builder()
                            .finishReason("STOP")
                            .usage(new LlmUsage(1, 2, 3))
                            .build());
                    return Flux.just("hi");
                });
        ChatProjectActionStreamEmitterFactory emitterFactory = Mockito.mock(ChatProjectActionStreamEmitterFactory.class);
        Mockito.when(emitterFactory.create(any(), any(), any())).thenReturn(ChatProjectActionStreamEmitter.disabled());

        DefaultChatApplicationService service = new DefaultChatApplicationService(
                fakeStreamFactory,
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
                Duration.ofMillis(300),
                emitterFactory);
        ChatExecutionCommand command = ChatExecutionCommand.builder()
                .requestContext(new RequestContext("trace-discuss", "request-discuss", null, null, null, Map.of(), Map.of()))
                .providerName("OpenAI")
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o-mini"))
                .providerConfig(new ProviderConfigRefDto("OpenAI", "default"))
                .requestBodyApiKeys(Map.of("OpenAI", "sk-test"))
                .chatMode(new com.bolt.workbench.backend.modules.chat.domain.mode.ChatMode("discuss"))
                .messages(List.of(new ChatMessage("user", ChatMessageRole.USER, "hi", List.of(), List.of(), List.of(), Map.of())))
                .build();

        List<StreamEventDto> events = service.stream(command).collectList().block();

        ArgumentCaptor<String> modeCaptor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(emitterFactory).create(any(), any(), modeCaptor.capture());
        assertEquals("discuss", modeCaptor.getValue());
        assertEquals(0L, events.stream().filter(ProjectActionEventDto.class::isInstance).count());
    }

    /**
     * T05 第三个小阶段：build 模式 + 双 flag 全开 + 注入真实 Factory 的端到端集成，
     * 验证下游 Flux 同时保留 legacy token 与按序输出 artifact.open→file.open→file.delta→file.close→artifact.close。
     */
    @Test
    void shouldEmitOrderedProjectActionEventsWithRealFactoryInBuildMode() {
        FakeChatStreamFactory fakeStreamFactory = new FakeChatStreamFactory(
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new ProjectActionStreamEventMapper());
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        ChatPersistenceOrchestrator persistenceOrchestrator = Mockito.mock(ChatPersistenceOrchestrator.class);
        ChatRunRecorder chatRunRecorder = Mockito.mock(ChatRunRecorder.class);
        ChatRunStateGateway chatRunStateGateway = Mockito.mock(ChatRunStateGateway.class);
        Mockito.when(chatRunStateGateway.tryAcquireLock(any())).thenReturn(true);
        Mockito.when(persistenceOrchestrator.begin(any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(1301L).build())
                .userMessage(ChatMessageRecord.builder().id(1302L).build())
                .run(ChatRunRecord.builder().id(2302L).build())
                .build());
        Mockito.when(persistenceOrchestrator.complete(any(), any(), any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(1301L).build())
                .userMessage(ChatMessageRecord.builder().id(1302L).build())
                .assistantMessage(ChatMessageRecord.builder().id(1303L).build())
                .run(ChatRunRecord.builder().id(2302L).assistantMessageId(1303L).build())
                .build());
        stubPreparedExecution(llmCallApplicationService);
        // 拆 tokens 模拟模型流式吐出完整 legacy artifact，由 mapTokenEvent 累积到 executionState 后由 emitter 末尾统一 emit。
        Mockito.when(llmCallApplicationService.streamPreparedExecution(any(), nullable(Consumer.class)))
                .thenAnswer(invocation -> {
                    Consumer<LlmTextResult> completionConsumer = invocation.getArgument(1);
                    completionConsumer.accept(LlmTextResult.builder()
                            .finishReason("STOP")
                            .usage(new LlmUsage(2, 4, 6))
                            .build());
                    return Flux.just(
                            "<boltArtifact id=\"demo\" title=\"Pkg\">",
                            "<boltAction type=\"file\" filePath=\"src/App.tsx\">",
                            "\nhello\n",
                            "</boltAction>",
                            "</boltArtifact>");
                });

        // 真实 Factory：注入真实 parser/normalizer/mapper 与双 flag 全开的 stub，覆盖生产 Factory 闸门通路。
        EnabledProjectActionFlagsStub flags = new EnabledProjectActionFlagsStub();
        ChatProjectActionStreamEmitterFactory realFactory = new ChatProjectActionStreamEmitterFactory(
                new com.bolt.workbench.backend.modules.chat.infrastructure.projectaction.LegacyBoltArtifactParser(),
                new com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionNormalizer(
                        new com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionValidator()),
                new ProjectActionStreamEventMapper(),
                flags);

        DefaultChatApplicationService service = new DefaultChatApplicationService(
                fakeStreamFactory,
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
                Duration.ofMillis(300),
                realFactory);
        ChatExecutionCommand command = ChatExecutionCommand.builder()
                .requestContext(new RequestContext("trace-pa-real", "request-pa-real", null, null, null, Map.of(), Map.of()))
                .providerName("OpenAI")
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o-mini"))
                .providerConfig(new ProviderConfigRefDto("OpenAI", "default"))
                .requestBodyApiKeys(Map.of("OpenAI", "sk-test"))
                .chatMode(new com.bolt.workbench.backend.modules.chat.domain.mode.ChatMode("build"))
                .messages(List.of(new ChatMessage("user", ChatMessageRole.USER, "hello", List.of(), List.of(), List.of(), Map.of())))
                .build();

        List<StreamEventDto> events = service.stream(command).collectList().block();

        // 1) legacy token 必须按原序透传，不能被结构化事件替换。
        java.util.List<String> tokens = new java.util.ArrayList<>();
        for (StreamEventDto event : events) {
            if (event instanceof TokenEventDto tokenEvent) {
                tokens.add(tokenEvent.getToken());
            }
        }
        assertEquals(List.of(
                        "<boltArtifact id=\"demo\" title=\"Pkg\">",
                        "<boltAction type=\"file\" filePath=\"src/App.tsx\">",
                        "\nhello\n",
                        "</boltAction>",
                        "</boltArtifact>"),
                tokens,
                "原始 legacy token 必须保留并按原序输出");

        // 2) ProjectAction 事件序列严格按 artifact.open → file.open → file.delta → file.close → artifact.close。
        java.util.List<ProjectActionEventDto> projectActionEvents = events.stream()
                .filter(ProjectActionEventDto.class::isInstance)
                .map(ProjectActionEventDto.class::cast)
                .toList();
        assertEquals(
                List.of("artifact.open", "file.open", "file.delta", "file.close", "artifact.close"),
                projectActionEvents.stream().map(ProjectActionEventDto::getEvent).toList(),
                "ProjectAction 事件需严格按 artifact.open→file.open→file.delta→file.close→artifact.close 顺序");

        // 3) sequence 从 1 起步单调递增、artifactId/runId/traceId 三件套一致。
        for (int i = 0; i < projectActionEvents.size(); i++) {
            ProjectActionEventDto evt = projectActionEvents.get(i);
            assertEquals(i + 1, evt.getSequence(), "sequence 必须从 1 起步并单调递增");
            assertEquals("demo", evt.getArtifactId(), "artifactId 必须沿用 boltArtifact 的 id");
            assertEquals("2302", evt.getRunId(), "runId 必须沿用 persistence run id");
            assertEquals("trace-pa-real", evt.getTraceId(), "traceId 必须与 RequestContext 一致");
        }

        // 4) file.delta 必须携带模型吐出的文件正文。
        ProjectActionEventDto fileDelta = projectActionEvents.get(2);
        assertEquals("file.delta", fileDelta.getEvent());
        assertEquals("hello", fileDelta.getPayload().get("contentDelta"));

        // 5) artifact.close 必须早于 done，确保结构化 tail 在成功 tail 之前出齐，不出现悬挂 open。
        int artifactCloseIndex = -1;
        int doneIndex = -1;
        for (int i = 0; i < events.size(); i++) {
            if (events.get(i) instanceof ProjectActionEventDto pa && "artifact.close".equals(pa.getEvent())) {
                artifactCloseIndex = i;
            }
            if (events.get(i) instanceof DoneEventDto) {
                doneIndex = i;
            }
        }
        assertEquals(true, artifactCloseIndex >= 0 && doneIndex > artifactCloseIndex,
                "artifact.close 必须存在且早于 done 事件");
    }

    /**
     * T05 第三个小阶段：discuss 模式 + 双 flag 全开 + 注入真实 Factory；Factory 三闸门拒绝 discuss → 退化为 disabled emitter，
     * 下游不应出现任何 ProjectAction 事件，但 legacy token 仍按原序透传。
     */
    @Test
    void shouldNotEmitProjectActionWithRealFactoryInDiscussMode() {
        FakeChatStreamFactory fakeStreamFactory = new FakeChatStreamFactory(
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new ProjectActionStreamEventMapper());
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        ChatPersistenceOrchestrator persistenceOrchestrator = Mockito.mock(ChatPersistenceOrchestrator.class);
        ChatRunRecorder chatRunRecorder = Mockito.mock(ChatRunRecorder.class);
        ChatRunStateGateway chatRunStateGateway = Mockito.mock(ChatRunStateGateway.class);
        Mockito.when(chatRunStateGateway.tryAcquireLock(any())).thenReturn(true);
        Mockito.when(persistenceOrchestrator.begin(any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(1401L).build())
                .userMessage(ChatMessageRecord.builder().id(1402L).build())
                .run(ChatRunRecord.builder().id(2402L).build())
                .build());
        Mockito.when(persistenceOrchestrator.complete(any(), any(), any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(1401L).build())
                .userMessage(ChatMessageRecord.builder().id(1402L).build())
                .assistantMessage(ChatMessageRecord.builder().id(1403L).build())
                .run(ChatRunRecord.builder().id(2402L).assistantMessageId(1403L).build())
                .build());
        stubPreparedExecution(llmCallApplicationService);
        Mockito.when(llmCallApplicationService.streamPreparedExecution(any(), nullable(Consumer.class)))
                .thenAnswer(invocation -> {
                    Consumer<LlmTextResult> completionConsumer = invocation.getArgument(1);
                    completionConsumer.accept(LlmTextResult.builder()
                            .finishReason("STOP")
                            .usage(new LlmUsage(1, 2, 3))
                            .build());
                    return Flux.just(
                            "<boltArtifact id=\"demo\" title=\"Pkg\">",
                            "<boltAction type=\"file\" filePath=\"src/App.tsx\">x</boltAction>",
                            "</boltArtifact>");
                });

        // 双 flag 全开 + 真实 Factory；但 chatMode=discuss → Factory 闸门返回 disabled emitter。
        EnabledProjectActionFlagsStub flags = new EnabledProjectActionFlagsStub();
        ChatProjectActionStreamEmitterFactory realFactory = new ChatProjectActionStreamEmitterFactory(
                new com.bolt.workbench.backend.modules.chat.infrastructure.projectaction.LegacyBoltArtifactParser(),
                new com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionNormalizer(
                        new com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionValidator()),
                new ProjectActionStreamEventMapper(),
                flags);

        DefaultChatApplicationService service = new DefaultChatApplicationService(
                fakeStreamFactory,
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
                Duration.ofMillis(300),
                realFactory);
        ChatExecutionCommand command = ChatExecutionCommand.builder()
                .requestContext(new RequestContext("trace-discuss-real", "request-discuss-real", null, null, null, Map.of(), Map.of()))
                .providerName("OpenAI")
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o-mini"))
                .providerConfig(new ProviderConfigRefDto("OpenAI", "default"))
                .requestBodyApiKeys(Map.of("OpenAI", "sk-test"))
                .chatMode(new com.bolt.workbench.backend.modules.chat.domain.mode.ChatMode("discuss"))
                .messages(List.of(new ChatMessage("user", ChatMessageRole.USER, "hello", List.of(), List.of(), List.of(), Map.of())))
                .build();

        List<StreamEventDto> events = service.stream(command).collectList().block();

        // 1) discuss 模式：流中不应出现任何 ProjectAction 事件（反向断言）。
        assertEquals(0L,
                events.stream().filter(ProjectActionEventDto.class::isInstance).count(),
                "discuss 模式下结构化事件总数必须为 0");

        // 2) legacy token 仍必须按原序透传，证明禁用结构化事件不影响主链路。
        java.util.List<String> tokens = new java.util.ArrayList<>();
        for (StreamEventDto event : events) {
            if (event instanceof TokenEventDto tokenEvent) {
                tokens.add(tokenEvent.getToken());
            }
        }
        assertEquals(List.of(
                        "<boltArtifact id=\"demo\" title=\"Pkg\">",
                        "<boltAction type=\"file\" filePath=\"src/App.tsx\">x</boltAction>",
                        "</boltArtifact>"),
                tokens,
                "discuss 模式下 legacy token 仍必须按原序透传");
    }

    /**
     * T05 第四个小阶段（优先项 2）：build 模式 + 真实 Factory + 双 flag 全开下，上游流在 artifact 未闭合时报错，
     * 必须经 onErrorResume 走 handleStreamingError 兜底路径：
     * 1) 绝不发出 DoneEventDto；
     * 2) 任何尚未关闭的 artifact.open 必须由 closeOpenArtifacts() 兜底补发对应 artifact.close；
     * 3) 末尾依次发出 [兜底 artifact.close*] → terminal AnnotationEventDto → ErrorEventDto；
     * 4) ErrorEventDto 是流末尾且唯一；
     * 5) legacy token 必须按原序透传，结构化失败不抹掉 token。
     */
    @Test
    void shouldCloseOpenArtifactsAndEmitErrorWithoutDoneOnUpstreamErrorMidArtifact() {
        FakeChatStreamFactory fakeStreamFactory = new FakeChatStreamFactory(
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new ProjectActionStreamEventMapper());
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        ChatPersistenceOrchestrator persistenceOrchestrator = Mockito.mock(ChatPersistenceOrchestrator.class);
        ChatRunRecorder chatRunRecorder = Mockito.mock(ChatRunRecorder.class);
        ChatRunStateGateway chatRunStateGateway = Mockito.mock(ChatRunStateGateway.class);
        Mockito.when(chatRunStateGateway.tryAcquireLock(any())).thenReturn(true);
        Mockito.when(persistenceOrchestrator.begin(any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(1501L).build())
                .userMessage(ChatMessageRecord.builder().id(1502L).build())
                .run(ChatRunRecord.builder().id(2502L).build())
                .build());
        // 失败路径走 fail 分支；返回带 FAILED 状态的终态会话，便于 terminal annotation 携带 terminalStatus=FAILED。
        Mockito.when(persistenceOrchestrator.fail(any(), any(), any(), any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(1501L).build())
                .userMessage(ChatMessageRecord.builder().id(1502L).build())
                .run(ChatRunRecord.builder().id(2502L).status(ChatRunStatus.FAILED.name()).build())
                .build());
        stubPreparedExecution(llmCallApplicationService);
        // 上游流：先吐出未闭合的 <boltArtifact><boltAction ...>partial，再以 RuntimeException("boom") 中断。
        Mockito.when(llmCallApplicationService.streamPreparedExecution(any(), nullable(Consumer.class)))
                .thenReturn(Flux.concat(
                        Flux.just(
                                "<boltArtifact id=\"boom\" title=\"Pkg\">",
                                "<boltAction type=\"file\" filePath=\"src/App.tsx\">partial"),
                        Flux.<String>error(new RuntimeException("boom"))));

        EnabledProjectActionFlagsStub flags = new EnabledProjectActionFlagsStub();
        ChatProjectActionStreamEmitterFactory realFactory = new ChatProjectActionStreamEmitterFactory(
                new com.bolt.workbench.backend.modules.chat.infrastructure.projectaction.LegacyBoltArtifactParser(),
                new com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionNormalizer(
                        new com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionValidator()),
                new ProjectActionStreamEventMapper(),
                flags);

        DefaultChatApplicationService service = new DefaultChatApplicationService(
                fakeStreamFactory,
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
                Duration.ofMillis(300),
                realFactory);
        ChatExecutionCommand command = ChatExecutionCommand.builder()
                .requestContext(new RequestContext("trace-pa-err", "request-pa-err", null, null, null, Map.of(), Map.of()))
                .providerName("OpenAI")
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o-mini"))
                .providerConfig(new ProviderConfigRefDto("OpenAI", "default"))
                .requestBodyApiKeys(Map.of("OpenAI", "sk-test"))
                .chatMode(new com.bolt.workbench.backend.modules.chat.domain.mode.ChatMode("build"))
                .messages(List.of(new ChatMessage("user", ChatMessageRole.USER, "hello", List.of(), List.of(), List.of(), Map.of())))
                .build();

        List<StreamEventDto> events = service.stream(command).collectList().block();

        // 1) 失败路径必须不发 DoneEventDto；这是 T05 “失败/取消/超时不产生悬挂 action” 的关键守门点。
        assertEquals(0L, events.stream().filter(DoneEventDto.class::isInstance).count(),
                "失败路径不得发出 DoneEventDto");

        // 2) ErrorEventDto 必须是流末尾事件，且整流唯一。
        assertEquals(1L, events.stream().filter(ErrorEventDto.class::isInstance).count(),
                "失败路径只能出一个 ErrorEventDto");
        ErrorEventDto errorEvent = assertInstanceOf(ErrorEventDto.class, events.get(events.size() - 1));
        assertEquals("trace-pa-err", errorEvent.getTraceId(), "ErrorEventDto traceId 必须与 RequestContext 一致");

        // 3) terminal AnnotationEventDto 必须紧邻 ErrorEventDto 之前，且携带 terminalStatus=FAILED；任何兜底 artifact.close 必须再前置。
        AnnotationEventDto terminalAnnotation = assertInstanceOf(AnnotationEventDto.class, events.get(events.size() - 2));
        assertEquals("chatRun", terminalAnnotation.getAnnotationType(), "terminal annotation 必须是 chatRun 元数据");
        assertEquals("FAILED", terminalAnnotation.getPayload().get("terminalStatus"),
                "未携带 timeout/cancel 语义的 RuntimeException 必须解析为 FAILED 终态");

        // 4) 收集 ProjectAction artifact.open / artifact.close，断言 open 与 close 数量一致 → 不留悬挂 open。
        int openCount = 0;
        int closeCount = 0;
        int lastArtifactCloseIdx = -1;
        int terminalAnnotationIdx = events.size() - 2;
        for (int i = 0; i < events.size(); i++) {
            if (events.get(i) instanceof ProjectActionEventDto pa) {
                if ("artifact.open".equals(pa.getEvent())) {
                    openCount++;
                } else if ("artifact.close".equals(pa.getEvent())) {
                    closeCount++;
                    lastArtifactCloseIdx = i;
                }
            }
        }
        assertEquals(openCount, closeCount,
                "失败路径下 artifact.open 与 artifact.close 数量必须一致，不允许残留悬挂 open");
        if (lastArtifactCloseIdx >= 0) {
            // 若存在兜底 artifact.close，必须严格早于 terminal annotation。
            assertEquals(true, lastArtifactCloseIdx < terminalAnnotationIdx,
                    "兜底 artifact.close 必须早于 terminal annotation");
        }

        // 5) legacy token 按原序透传：失败前已透传的 token 不应被结构化失败抹掉。
        java.util.List<String> tokens = new java.util.ArrayList<>();
        for (StreamEventDto event : events) {
            if (event instanceof TokenEventDto tokenEvent) {
                tokens.add(tokenEvent.getToken());
            }
        }
        assertEquals(List.of(
                        "<boltArtifact id=\"boom\" title=\"Pkg\">",
                        "<boltAction type=\"file\" filePath=\"src/App.tsx\">partial"),
                tokens,
                "失败前的 legacy token 必须按原序透传");
    }

    /**
     * T05 第五个小阶段（cancel 路径 focused test）：build 模式 + 真实 Factory + 双 flag 全开下，上游流在 artifact 未闭合时被
     * cancellationSignal 中断，必须经 onErrorResume 走 handleStreamingError 兜底路径：
     * 1) 绝不发出 DoneEventDto；
     * 2) 任何尚未关闭的 artifact.open 必须由 closeOpenArtifacts() 兜底补发对应 artifact.close（open/close 数量一致）；
     * 3) 末尾依次发出 [兜底 artifact.close*] → terminal AnnotationEventDto(terminalStatus=CANCELLED) → ErrorEventDto；
     * 4) ErrorEventDto 是流末尾且唯一；
     * 5) legacy token 必须按原序透传，cancel 不抹掉已透传的 token；
     * 6) 终态走 persistenceOrchestrator.cancel(...)，绝不能走 fail/complete。
     * 触发方式：chatRunStateGateway.isCancelled(runId) 持续返回 true，cancellation 轮询间隔设为 50ms；
     * 上游流先吐出部分 legacy token 再永不完成（Flux.never），让 takeUntilOther(cancellationSignal) 把
     * ChatRunCancelledException 注入主链，从而走 onErrorResume → handleStreamingError 兜底路径。
     */
    @Test
    void shouldCloseOpenArtifactsAndEmitCancelledTerminalWithoutDoneOnCancelMidArtifact() {
        FakeChatStreamFactory fakeStreamFactory = new FakeChatStreamFactory(
                new ChatStreamEventMapper(),
                new DefaultChatProgressCoordinator(),
                new ProjectActionStreamEventMapper());
        LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
        ChatPersistenceOrchestrator persistenceOrchestrator = Mockito.mock(ChatPersistenceOrchestrator.class);
        ChatRunRecorder chatRunRecorder = Mockito.mock(ChatRunRecorder.class);
        ChatRunStateGateway chatRunStateGateway = Mockito.mock(ChatRunStateGateway.class);
        Mockito.when(chatRunStateGateway.tryAcquireLock(any())).thenReturn(true);
        // 关键：让 cancellation 轮询首个 tick 即返回 cancelled，触发主链路抛 ChatRunCancelledException。
        Mockito.when(chatRunStateGateway.isCancelled(any())).thenReturn(true);
        Mockito.when(persistenceOrchestrator.begin(any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(1601L).build())
                .userMessage(ChatMessageRecord.builder().id(1602L).build())
                .run(ChatRunRecord.builder().id(2602L).build())
                .build());
        // 取消路径走 cancel 分支；返回带 CANCELLED 状态的终态会话，便于 terminal annotation 携带 terminalStatus=CANCELLED。
        Mockito.when(persistenceOrchestrator.cancel(any(), any(), any())).thenReturn(ChatPersistenceSession.builder()
                .conversation(ChatConversation.builder().id(1601L).build())
                .userMessage(ChatMessageRecord.builder().id(1602L).build())
                .run(ChatRunRecord.builder().id(2602L).status(ChatRunStatus.CANCELLED.name()).build())
                .build());
        stubPreparedExecution(llmCallApplicationService);
        // 上游流：先吐出未闭合的 <boltArtifact><boltAction ...>partial，再永不完成，等待 cancellationSignal 注入异常。
        Mockito.when(llmCallApplicationService.streamPreparedExecution(any(), nullable(Consumer.class)))
                .thenReturn(Flux.concat(
                        Flux.just(
                                "<boltArtifact id=\"cancel\" title=\"Pkg\">",
                                "<boltAction type=\"file\" filePath=\"src/App.tsx\">partial"),
                        Flux.<String>never()));

        EnabledProjectActionFlagsStub flags = new EnabledProjectActionFlagsStub();
        ChatProjectActionStreamEmitterFactory realFactory = new ChatProjectActionStreamEmitterFactory(
                new com.bolt.workbench.backend.modules.chat.infrastructure.projectaction.LegacyBoltArtifactParser(),
                new com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionNormalizer(
                        new com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionValidator()),
                new ProjectActionStreamEventMapper(),
                flags);

        DefaultChatApplicationService service = new DefaultChatApplicationService(
                fakeStreamFactory,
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
                // 短 poll interval 加快测试反应：50ms 即可在 collectList().block() 内可靠触发 cancellation。
                Duration.ofMillis(50),
                realFactory);
        ChatExecutionCommand command = ChatExecutionCommand.builder()
                .requestContext(new RequestContext("trace-pa-cancel", "request-pa-cancel", null, null, null, Map.of(), Map.of()))
                .providerName("OpenAI")
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o-mini"))
                .providerConfig(new ProviderConfigRefDto("OpenAI", "default"))
                .requestBodyApiKeys(Map.of("OpenAI", "sk-test"))
                .chatMode(new com.bolt.workbench.backend.modules.chat.domain.mode.ChatMode("build"))
                .messages(List.of(new ChatMessage("user", ChatMessageRole.USER, "hello", List.of(), List.of(), List.of(), Map.of())))
                .build();

        List<StreamEventDto> events = service.stream(command).collectList().block();

        // 1) cancel 路径必须不发 DoneEventDto；这是 T05 “失败/取消/超时不产生悬挂 action” 的关键守门点。
        assertEquals(0L, events.stream().filter(DoneEventDto.class::isInstance).count(),
                "cancel 路径不得发出 DoneEventDto");

        // 2) ErrorEventDto 必须是流末尾事件，且整流唯一。
        assertEquals(1L, events.stream().filter(ErrorEventDto.class::isInstance).count(),
                "cancel 路径只能出一个 ErrorEventDto");
        ErrorEventDto errorEvent = assertInstanceOf(ErrorEventDto.class, events.get(events.size() - 1));
        assertEquals("trace-pa-cancel", errorEvent.getTraceId(), "ErrorEventDto traceId 必须与 RequestContext 一致");

        // 3) terminal AnnotationEventDto 必须紧邻 ErrorEventDto 之前，且携带 terminalStatus=CANCELLED；任何兜底 artifact.close 必须再前置。
        AnnotationEventDto terminalAnnotation = assertInstanceOf(AnnotationEventDto.class, events.get(events.size() - 2));
        assertEquals("chatRun", terminalAnnotation.getAnnotationType(), "terminal annotation 必须是 chatRun 元数据");
        assertEquals("CANCELLED", terminalAnnotation.getPayload().get("terminalStatus"),
                "ChatRunCancelledException 必须解析为 CANCELLED 终态");

        // 4) 收集 ProjectAction artifact.open / artifact.close，断言 open 与 close 数量一致 → 不留悬挂 open。
        int openCount = 0;
        int closeCount = 0;
        int lastArtifactCloseIdx = -1;
        int terminalAnnotationIdx = events.size() - 2;
        for (int i = 0; i < events.size(); i++) {
            if (events.get(i) instanceof ProjectActionEventDto pa) {
                if ("artifact.open".equals(pa.getEvent())) {
                    openCount++;
                } else if ("artifact.close".equals(pa.getEvent())) {
                    closeCount++;
                    lastArtifactCloseIdx = i;
                }
            }
        }
        assertEquals(openCount, closeCount,
                "cancel 路径下 artifact.open 与 artifact.close 数量必须一致，不允许残留悬挂 open");
        if (lastArtifactCloseIdx >= 0) {
            // 若存在兜底 artifact.close，必须严格早于 terminal annotation。
            assertEquals(true, lastArtifactCloseIdx < terminalAnnotationIdx,
                    "兜底 artifact.close 必须早于 terminal annotation");
        }

        // 5) legacy token 按原序透传：cancel 前已透传的 token 不应被 cancel 抹掉。
        java.util.List<String> tokens = new java.util.ArrayList<>();
        for (StreamEventDto event : events) {
            if (event instanceof TokenEventDto tokenEvent) {
                tokens.add(tokenEvent.getToken());
            }
        }
        assertEquals(List.of(
                        "<boltArtifact id=\"cancel\" title=\"Pkg\">",
                        "<boltAction type=\"file\" filePath=\"src/App.tsx\">partial"),
                tokens,
                "cancel 前的 legacy token 必须按原序透传");

        // 6) cancel 路径必须走 persistenceOrchestrator.cancel(...)，不得走 fail/complete 分支。
        Mockito.verify(persistenceOrchestrator).cancel(any(), any(), any());
        Mockito.verify(persistenceOrchestrator, Mockito.never()).fail(any(), any(), any(), any());
        Mockito.verify(persistenceOrchestrator, Mockito.never()).complete(any(), any(), any());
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
        Mockito.when(llmCallApplicationService.streamPreparedExecution(any(), nullable(Consumer.class)))
                .thenAnswer(invocation -> {
                    Consumer<LlmTextResult> completionConsumer = invocation.getArgument(1);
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

        ChatExecutionCommand command = ChatExecutionCommand.builder()
                .requestContext(new RequestContext("trace-native", "request-native", null, null, null, Map.of(), Map.of()))
                .providerName("OpenAI")
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o-mini"))
                .providerConfig(new ProviderConfigRefDto("OpenAI", "default"))
                .requestBodyApiKeys(Map.of("OpenAI", "sk-test"))
                .chatMode(new com.bolt.workbench.backend.modules.chat.domain.mode.ChatMode("build"))
                .messages(List.of(new ChatMessage("user", ChatMessageRole.USER, "hi", List.of(), List.of(), List.of(), Map.of())))
                .build();

        service.stream(command).collectList().block();

        ArgumentCaptor<LlmCallApplicationService.PreparedExecution> captor =
                ArgumentCaptor.forClass(LlmCallApplicationService.PreparedExecution.class);
        Mockito.verify(llmCallApplicationService).streamPreparedExecution(captor.capture(), nullable(Consumer.class));
        LlmCallApplicationService.PreparedExecution prepared = captor.getValue();
        assertEquals(2, prepared.getOptions().getToolSpecifications().size());
        assertEquals(true, prepared.getOptions().nativeToolModeEnabled());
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

    /**
     * 测试辅助 stub：双 ProjectAction flag 全开，避免对 final 类做 Mockito 桩。
     */
    private static final class EnabledProjectActionFlagsStub
            extends com.bolt.workbench.backend.common.flag.FeatureFlagService {
        EnabledProjectActionFlagsStub() {
            super(new com.bolt.workbench.backend.common.flag.FeatureRoutePolicy(
                    new com.bolt.workbench.backend.config.FeatureFlagConfig()));
        }

        @Override
        public boolean useProjectActionEvents() {
            return true;
        }

        @Override
        public boolean useProjectActionLegacyNormalize() {
            return true;
        }
    }
}
