package com.bolt.workbench.backend.modules.chat.application.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.domain.mode.ChatMode;
import com.bolt.workbench.backend.modules.chat.domain.repository.ChatRunRepository;
import com.bolt.workbench.backend.modules.chat.domain.repository.ChatRunUsageRepository;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunRecord;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class DefaultChatRunRecorderTest {

    private final ChatRunRepository chatRunRepository = mock(ChatRunRepository.class);
    private final ChatRunUsageRepository chatRunUsageRepository = mock(ChatRunUsageRepository.class);
    private final DbTimeProvider dbTimeProvider = () -> OffsetDateTime.parse("2026-05-16T10:00:00Z");
    private final DefaultChatRunRecorder recorder = new DefaultChatRunRecorder(
            chatRunRepository,
            chatRunUsageRepository,
            dbTimeProvider);

    /**
     * 验证内部命令未携带 chatMode 时，ChatRun 初始化不会写出 null mode。
     */
    @Test
    void shouldUseDefaultModeWhenCommandModeIsMissing() {
        when(chatRunRepository.create(any(ChatRunRecord.class))).thenAnswer(invocation -> {
            ChatRunRecord record = invocation.getArgument(0);
            record.setId(101L);
            return record;
        });

        recorder.initializeOrThrow(ChatExecutionCommand.builder().build(), new ChatExecutionState());

        ArgumentCaptor<ChatRunRecord> captor = ArgumentCaptor.forClass(ChatRunRecord.class);
        verify(chatRunRepository).create(captor.capture());
        verify(chatRunRepository).markStreaming(eq(101L), any(OffsetDateTime.class));
        assertEquals(ChatMode.DEFAULT_VALUE, captor.getValue().getMode());
    }

    /**
     * 验证空白 chatMode 也会在落库前收口，避免 NOT NULL 约束失败。
     */
    @Test
    void shouldUseDefaultModeWhenCommandModeIsBlank() {
        when(chatRunRepository.create(any(ChatRunRecord.class))).thenAnswer(invocation -> {
            ChatRunRecord record = invocation.getArgument(0);
            record.setId(102L);
            return record;
        });
        ChatExecutionCommand command = ChatExecutionCommand.builder()
                .chatMode(new ChatMode(" "))
                .build();

        recorder.initializeOrThrow(command, new ChatExecutionState());

        ArgumentCaptor<ChatRunRecord> captor = ArgumentCaptor.forClass(ChatRunRecord.class);
        verify(chatRunRepository).create(captor.capture());
        assertEquals(ChatMode.DEFAULT_VALUE, captor.getValue().getMode());
    }
}
