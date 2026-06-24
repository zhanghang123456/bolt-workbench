package com.bolt.workbench.backend.modules.chat.application.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.chat.application.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.conversation.ChatConversationResolver;
import com.bolt.workbench.backend.modules.chat.application.message.ChatMessageRecorder;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversationRepository;
import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversation;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessageRecord;
import com.bolt.workbench.backend.modules.chat.domain.repository.ChatRunRepository;
import com.bolt.workbench.backend.modules.chat.domain.repository.ChatRunUsageRepository;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunRecord;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunStatus;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunUsageRecord;
import com.bolt.workbench.backend.modules.chat.domain.runid.ChatRunId;
import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.workspace.domain.WorkspaceRepository;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

class DefaultChatPersistenceOrchestratorTest {

    private final ChatConversationResolver conversationResolver = Mockito.mock(ChatConversationResolver.class);
    private final ChatMessageRecorder messageRecorder = Mockito.mock(ChatMessageRecorder.class);
    private final ChatRunRepository runRepository = Mockito.mock(ChatRunRepository.class);
    private final ChatRunUsageRepository usageRepository = Mockito.mock(ChatRunUsageRepository.class);
    private final ChatConversationRepository conversationRepository = Mockito.mock(ChatConversationRepository.class);
    private final WorkspaceRepository workspaceRepository = Mockito.mock(WorkspaceRepository.class);
    private final DbTimeProvider dbTimeProvider = () -> OffsetDateTime.parse("2026-05-04T12:00:00Z");
    private final DefaultChatPersistenceOrchestrator orchestrator = new DefaultChatPersistenceOrchestrator(
            conversationResolver,
            messageRecorder,
            runRepository,
            usageRepository,
            conversationRepository,
            workspaceRepository,
            dbTimeProvider);

    @Test
    void beginCreatesConversationUserMessageAndRunWhenConversationIdMissing() {
        ChatExecutionCommand command = command(null);
        ChatConversation conversation = conversation(101L);
        ChatMessageRecord userMessage = userMessage(201L, conversation.getId());
        when(conversationResolver.resolve(command)).thenReturn(conversation);
        when(messageRecorder.recordUserMessage(command, conversation)).thenReturn(userMessage);
        when(runRepository.create(any(ChatRunRecord.class))).thenAnswer(invocation -> {
            ChatRunRecord record = invocation.getArgument(0);
            record.setId(301L);
            return record;
        });

        ChatPersistenceSession session = orchestrator.begin(command);

        assertSame(conversation, session.getConversation());
        assertSame(userMessage, session.getUserMessage());
        assertEquals(301L, session.getRun().getId());
        assertEquals(ChatRunStatus.CREATED.name(), session.getRun().getStatus());
        assertEquals(101L, session.getRun().getConversationId());
        assertEquals(201L, session.getRun().getRequestMessageId());
    }

    @Test
    void beginAppendsUserMessageAndRunWhenConversationIdExists() {
        ChatExecutionCommand command = command("101");
        ChatConversation conversation = conversation(101L);
        ChatMessageRecord userMessage = userMessage(202L, conversation.getId());
        when(conversationResolver.resolve(command)).thenReturn(conversation);
        when(messageRecorder.recordUserMessage(command, conversation)).thenReturn(userMessage);
        when(runRepository.create(any(ChatRunRecord.class))).thenAnswer(invocation -> {
            ChatRunRecord record = invocation.getArgument(0);
            record.setId(302L);
            return record;
        });

        ChatPersistenceSession session = orchestrator.begin(command);

        assertEquals(101L, session.getConversation().getId());
        assertEquals(202L, session.getUserMessage().getId());
        assertEquals(302L, session.getRun().getId());
    }

    @Test
    void beginUsesResolverPolicyWhenConversationIdDoesNotExist() {
        ChatExecutionCommand command = command("999");
        ChatConversation createdByResolver = conversation(999L);
        ChatMessageRecord userMessage = userMessage(203L, createdByResolver.getId());
        when(conversationResolver.resolve(command)).thenReturn(createdByResolver);
        when(messageRecorder.recordUserMessage(command, createdByResolver)).thenReturn(userMessage);
        when(runRepository.create(any(ChatRunRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ChatPersistenceSession session = orchestrator.begin(command);

        assertEquals(999L, session.getConversation().getId());
    }

    @Test
    void beginFailureBeforeRunCreationDoesNotCreateOrphanRun() {
        ChatExecutionCommand command = command(null);
        ChatConversation conversation = conversation(101L);
        RuntimeException failure = new RuntimeException("message failed");
        when(conversationResolver.resolve(command)).thenReturn(conversation);
        when(messageRecorder.recordUserMessage(command, conversation)).thenThrow(failure);

        RuntimeException thrown = assertThrows(RuntimeException.class, () -> orchestrator.begin(command));

        assertSame(failure, thrown);
        verify(runRepository, never()).create(any(ChatRunRecord.class));
    }

    @Test
    void beginCreatesRunWithCreatedStatus() {
        ChatExecutionCommand command = command(null);
        ChatConversation conversation = conversation(101L);
        ChatMessageRecord userMessage = userMessage(201L, conversation.getId());
        when(conversationResolver.resolve(command)).thenReturn(conversation);
        when(messageRecorder.recordUserMessage(command, conversation)).thenReturn(userMessage);
        when(runRepository.create(any(ChatRunRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        orchestrator.begin(command);

        ArgumentCaptor<ChatRunRecord> captor = ArgumentCaptor.forClass(ChatRunRecord.class);
        verify(runRepository).create(captor.capture());
        assertEquals(ChatRunStatus.CREATED.name(), captor.getValue().getStatus());
        assertEquals("OpenAI", captor.getValue().getProvider());
    }


    @Test
    void completePersistsAssistantMessageUsageRunAndTouchesConversation() {
        ChatExecutionCommand command = command("101");
        ChatRunRecord run = ChatRunRecord.builder()
                .id(301L)
                .conversationId(101L)
                .status(ChatRunStatus.STREAMING.name())
                .build();
        ChatMessageRecord assistantMessage = ChatMessageRecord.builder()
                .id(401L)
                .conversationId(101L)
                .runId(301L)
                .role("assistant")
                .contentText("Answer\n<boltArtifact id=\"a\">x</boltArtifact>")
                .build();
        ChatExecutionState executionState = ChatExecutionState.builder()
                .runId(ChatRunId.fromLong(301L))
                .usage(new LlmUsage(3, 5, 8))
                .finishReason(new com.bolt.workbench.backend.modules.chat.domain.finishreason.ChatFinishReason("stop"))
                .build();
        when(runRepository.findById(301L)).thenReturn(java.util.Optional.of(run));
        when(messageRecorder.recordAssistantMessage(eq(command), eq(101L), eq(301L), eq(assistantMessage.getContentText()), Mockito.<Map<String, Object>>any()))
                .thenReturn(assistantMessage);
        when(usageRepository.upsertByRunId(any(ChatRunUsageRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ChatPersistenceSession session = orchestrator.complete(command, executionState, assistantMessage.getContentText());

        assertSame(assistantMessage, session.getAssistantMessage());
        assertEquals(401L, session.getRun().getAssistantMessageId());
        assertEquals(ChatRunStatus.COMPLETED.name(), session.getRun().getStatus());
        verify(messageRecorder).recordAssistantMessage(eq(command), eq(101L), eq(301L), eq(assistantMessage.getContentText()), Mockito.<Map<String, Object>>any());
        verify(runRepository).bindAssistantMessage(301L, 401L);
        ArgumentCaptor<ChatRunUsageRecord> usageCaptor = ArgumentCaptor.forClass(ChatRunUsageRecord.class);
        verify(usageRepository).upsertByRunId(usageCaptor.capture());
        assertEquals(301L, usageCaptor.getValue().getRunId());
        assertEquals(3, usageCaptor.getValue().getInputTokens());
        assertEquals(5, usageCaptor.getValue().getOutputTokens());
        assertEquals(8, usageCaptor.getValue().getTotalTokens());
        verify(runRepository).markCompleted(eq(301L), eq("stop"), any(OffsetDateTime.class));
        verify(conversationRepository).touch(eq(101L), any(OffsetDateTime.class));
    }

    @Test
    void completePersistsOnlySafeNativeToolMetadata() {
        ChatExecutionCommand command = command("101");
        ChatRunRecord run = ChatRunRecord.builder()
                .id(301L)
                .conversationId(101L)
                .status(ChatRunStatus.STREAMING.name())
                .build();
        ChatExecutionState executionState = ChatExecutionState.builder()
                .runId(ChatRunId.fromLong(301L))
                .nativeToolModeEnabled(true)
                .nativeToolCallCount(1)
                .nativeAcceptedActionCount(1)
                .nativeRejectedActionCount(0)
                .nativeToolSchemaHash("schema-hash")
                .nativeFilePaths(List.of("src/App.tsx"))
                .nativeContentHashes(List.of("content-hash"))
                .build();
        ChatMessageRecord assistantMessage = ChatMessageRecord.builder()
                .id(401L)
                .conversationId(101L)
                .runId(301L)
                .role("assistant")
                .contentText("Generated project files via native tool calls.")
                .build();
        when(runRepository.findById(301L)).thenReturn(java.util.Optional.of(run));
        when(messageRecorder.recordAssistantMessage(
                eq(command), eq(101L), eq(301L), eq(assistantMessage.getContentText()), Mockito.<Map<String, Object>>any()))
                .thenReturn(assistantMessage);

        orchestrator.complete(command, executionState, assistantMessage.getContentText());

        ArgumentCaptor<Map> metadataCaptor = ArgumentCaptor.forClass(Map.class);
        verify(messageRecorder).recordAssistantMessage(
                eq(command), eq(101L), eq(301L), eq(assistantMessage.getContentText()), metadataCaptor.capture());
        assertEquals(true, metadataCaptor.getValue().get("nativeToolMode"));
        assertEquals(List.of("src/App.tsx"), metadataCaptor.getValue().get("filePaths"));
        assertEquals(List.of("content-hash"), metadataCaptor.getValue().get("contentHashes"));
        assertEquals("schema-hash", metadataCaptor.getValue().get("toolSchemaHash"));
        org.assertj.core.api.Assertions.assertThat(metadataCaptor.getValue())
                .doesNotContainKeys("content", "stdout", "stderr", "stdoutTail", "stderrTail");
        org.assertj.core.api.Assertions.assertThat(metadataCaptor.getValue().toString())
                .doesNotContain("complete file content")
                .doesNotContain("sk-live-secret")
                .doesNotContain("arguments_json");
    }

    @Test
    void failPersistsPartialAssistantMessageMarksRunAndTouchesConversation() {
        ChatExecutionCommand command = command("101");
        ChatRunRecord run = runningRun(301L, 101L);
        ChatExecutionState executionState = ChatExecutionState.builder()
                .runId(ChatRunId.fromLong(301L))
                .build();
        ChatMessageRecord partialMessage = ChatMessageRecord.builder()
                .id(401L)
                .conversationId(101L)
                .runId(301L)
                .role("assistant")
                .contentText("partial")
                .metadata(Map.of("partial", true, "reason", ChatRunStatus.FAILED.name()))
                .build();
        when(runRepository.findById(301L)).thenReturn(java.util.Optional.of(run));
        when(messageRecorder.recordAssistantMessage(
                eq(command), eq(101L), eq(301L), eq("partial"), Mockito.<Map<String, Object>>any()))
                .thenReturn(partialMessage);

        ChatPersistenceSession session = orchestrator.fail(
                command, executionState, new IllegalStateException("boom"), "partial");

        assertSame(partialMessage, session.getAssistantMessage());
        assertEquals(ChatRunStatus.FAILED.name(), session.getRun().getStatus());
        ArgumentCaptor<Map> metadataCaptor = ArgumentCaptor.forClass(Map.class);
        verify(messageRecorder).recordAssistantMessage(
                eq(command), eq(101L), eq(301L), eq("partial"), metadataCaptor.capture());
        assertEquals(true, metadataCaptor.getValue().get("partial"));
        assertEquals(ChatRunStatus.FAILED.name(), metadataCaptor.getValue().get("reason"));
        verify(runRepository).bindAssistantMessage(301L, 401L);
        verify(runRepository).markFailed(
                eq(301L),
                eq(ErrorCodes.INTERNAL_ERROR),
                eq("boom"),
                eq(IllegalStateException.class.getName()),
                eq("trace-1"),
                any(OffsetDateTime.class));
        verify(conversationRepository).touch(eq(101L), any(OffsetDateTime.class));
    }

    @Test
    void cancelPersistsPartialAssistantMessageAndMovesCancellingToCancelled() {
        ChatExecutionCommand command = command("101");
        ChatRunRecord run = runningRun(302L, 101L);
        ChatExecutionState executionState = ChatExecutionState.builder()
                .runId(ChatRunId.fromLong(302L))
                .build();
        ChatMessageRecord partialMessage = ChatMessageRecord.builder()
                .id(402L)
                .conversationId(101L)
                .runId(302L)
                .role("assistant")
                .contentText("partial cancel")
                .build();
        when(runRepository.findById(302L)).thenReturn(java.util.Optional.of(run));
        when(messageRecorder.recordAssistantMessage(
                eq(command), eq(101L), eq(302L), eq("partial cancel"), Mockito.<Map<String, Object>>any()))
                .thenReturn(partialMessage);

        ChatPersistenceSession session = orchestrator.cancel(command, executionState, "partial cancel");

        assertSame(partialMessage, session.getAssistantMessage());
        assertEquals(ChatRunStatus.CANCELLED.name(), session.getRun().getStatus());
        ArgumentCaptor<Map> metadataCaptor = ArgumentCaptor.forClass(Map.class);
        verify(messageRecorder).recordAssistantMessage(
                eq(command), eq(101L), eq(302L), eq("partial cancel"), metadataCaptor.capture());
        assertEquals(true, metadataCaptor.getValue().get("partial"));
        assertEquals(ChatRunStatus.CANCELLED.name(), metadataCaptor.getValue().get("reason"));
        verify(runRepository).markCancelling(eq(302L), any(OffsetDateTime.class));
        verify(runRepository).markCancelled(
                eq(302L),
                eq(ErrorCodes.INVALID_REQUEST),
                eq("Chat run cancelled"),
                eq("cancelled"),
                any(OffsetDateTime.class));
        verify(conversationRepository).touch(eq(101L), any(OffsetDateTime.class));
    }

    @Test
    void timeoutPersistsPartialAssistantMessageMarksTimeoutAndTouchesConversation() {
        ChatExecutionCommand command = command("101");
        ChatRunRecord run = runningRun(303L, 101L);
        ChatExecutionState executionState = ChatExecutionState.builder()
                .runId(ChatRunId.fromLong(303L))
                .build();
        ChatMessageRecord partialMessage = ChatMessageRecord.builder()
                .id(403L)
                .conversationId(101L)
                .runId(303L)
                .role("assistant")
                .contentText("partial timeout")
                .build();
        when(runRepository.findById(303L)).thenReturn(java.util.Optional.of(run));
        when(messageRecorder.recordAssistantMessage(
                eq(command), eq(101L), eq(303L), eq("partial timeout"), Mockito.<Map<String, Object>>any()))
                .thenReturn(partialMessage);

        ChatPersistenceSession session = orchestrator.timeout(
                command, executionState, new RuntimeException("read timeout"), "partial timeout");

        assertSame(partialMessage, session.getAssistantMessage());
        assertEquals(ChatRunStatus.TIMEOUT.name(), session.getRun().getStatus());
        ArgumentCaptor<Map> metadataCaptor = ArgumentCaptor.forClass(Map.class);
        verify(messageRecorder).recordAssistantMessage(
                eq(command), eq(101L), eq(303L), eq("partial timeout"), metadataCaptor.capture());
        assertEquals(true, metadataCaptor.getValue().get("partial"));
        assertEquals(ChatRunStatus.TIMEOUT.name(), metadataCaptor.getValue().get("reason"));
        verify(runRepository).markTimeout(
                eq(303L),
                eq(ErrorCodes.INTERNAL_ERROR),
                eq("Request timed out"),
                eq(RuntimeException.class.getName()),
                any(OffsetDateTime.class));
        verify(conversationRepository).touch(eq(101L), any(OffsetDateTime.class));
    }

    @Test
    void terminalRunIsNotOverwrittenByFailureTransaction() {
        ChatExecutionCommand command = command("101");
        ChatRunRecord run = runningRun(304L, 101L);
        run.setStatus(ChatRunStatus.COMPLETED.name());
        ChatExecutionState executionState = ChatExecutionState.builder()
                .runId(ChatRunId.fromLong(304L))
                .build();
        when(runRepository.findById(304L)).thenReturn(java.util.Optional.of(run));

        ChatPersistenceSession session = orchestrator.fail(
                command, executionState, new IllegalStateException("late failure"), "partial");

        assertSame(run, session.getRun());
        verify(messageRecorder, never()).recordAssistantMessage(any(), any(), any(), any(), Mockito.<Map<String, Object>>any());
        verify(runRepository, never()).markFailed(any(), any(), any(), any(), any(), any());
        verify(conversationRepository, never()).touch(any(), any());
    }

    private ChatExecutionCommand command(String conversationId) {
        return ChatExecutionCommand.builder()
                .requestContext(new RequestContext("trace-1", "request-1", "web", "workspace-1", conversationId, Map.of(), Map.of()))
                .providerName("OpenAI")
                .modelSelection(new ModelSelection("OpenAI", "gpt-4o-mini"))
                .build();
    }

    private ChatConversation conversation(Long id) {
        return ChatConversation.builder()
                .id(id)
                .userId("user-1")
                .tenantId("workspace-1")
                .title("New chat")
                .status("ACTIVE")
                .source("api_chat")
                .build();
    }

    private ChatMessageRecord userMessage(Long id, Long conversationId) {
        return ChatMessageRecord.builder()
                .id(id)
                .conversationId(conversationId)
                .role("user")
                .contentText("hello")
                .sequenceNo(1L)
                .build();
    }

    private ChatRunRecord runningRun(Long id, Long conversationId) {
        return ChatRunRecord.builder()
                .id(id)
                .conversationId(conversationId)
                .status(ChatRunStatus.STREAMING.name())
                .build();
    }
}
