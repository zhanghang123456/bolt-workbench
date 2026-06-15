package com.bolt.workbench.backend.modules.chat.application.react.projectaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionIncrementalJsonParser;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionV2Emitter;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionValidator;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.application.tool.ToolCallFailureResult;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEventType;
import com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

class DefaultReActProjectActionBridgeTest {

    @Test
    void shouldReturnNoopSessionWhenEmitterMissing() {
        DefaultReActProjectActionBridge bridge = new DefaultReActProjectActionBridge(new EmptyObjectProvider<>());

        ReActProjectActionSession session = bridge.open("trace", "run", new ChatExecutionState());

        assertTrue(session.onLlmStreamEvent(LlmStreamEvent.textDelta("hello")).isEmpty());
        assertNull(session.takeAutoObservationFailure(LlmStreamEvent.textDelta("hello")));
    }

    @Test
    void shouldSurfaceStructuredFailureAndRecordSummary() {
        ProjectActionV2Emitter emitter = new ProjectActionV2Emitter(
                new ProjectActionValidator(),
                new ProjectActionIncrementalJsonParser(new ObjectMapper()));
        DefaultReActProjectActionBridge bridge = new DefaultReActProjectActionBridge(new SingleObjectProvider<>(emitter));
        ChatExecutionState executionState = ChatExecutionState.builder().build();

        ReActProjectActionSession session = bridge.open("trace", "run", executionState);
        List<ChatStreamEvent> deltaEvents = session.onLlmStreamEvent(LlmStreamEvent.toolCallArgumentsDelta(
                "call-1",
                0,
                "project_write_file",
                "{\"filePath\":\"../secret.txt\",\"content\":\"x"));

        assertEquals(List.of(ChatStreamEventType.PROJECT_ACTION_ACTION_ERROR),
                deltaEvents.stream().map(ChatStreamEvent::getType).toList());

        ToolCallFailureResult failure = session.takeAutoObservationFailure(LlmStreamEvent.toolCallCompleted(
                "call-1",
                0,
                "project_write_file",
                "{\"filePath\":\"../secret.txt\",\"content\":\"x\"}"));
        assertNotNull(failure);
        assertTrue(failure.shouldAutoToolResult());
        assertTrue(executionState.getNativeWrittenFilePaths().isEmpty());
        assertFalse(executionState.getNativeAcceptedActionCount() > 0);
    }

    @Test
    void shouldRecordClosedFileSummary() {
        ProjectActionV2Emitter emitter = new ProjectActionV2Emitter(
                new ProjectActionValidator(),
                new ProjectActionIncrementalJsonParser(new ObjectMapper()));
        DefaultReActProjectActionBridge bridge = new DefaultReActProjectActionBridge(new SingleObjectProvider<>(emitter));
        ChatExecutionState executionState = ChatExecutionState.builder().build();

        ReActProjectActionSession session = bridge.open("trace", "run", executionState);
        List<ChatStreamEvent> events = session.onLlmStreamEvent(LlmStreamEvent.toolCallArgumentsDelta(
                "call-ok",
                0,
                "project_write_file",
                "{\"filePath\":\"src/App.tsx\",\"content\":\"ok\"}"));

        assertTrue(events.stream().anyMatch(event -> event.getType() == ChatStreamEventType.PROJECT_ACTION_FILE_CLOSED));
        assertEquals(List.of("src/App.tsx"), executionState.getNativeWrittenFilePaths());
    }

    private static class EmptyObjectProvider<T> implements ObjectProvider<T> {

        @Override
        public T getObject(Object... args) {
            return null;
        }

        @Override
        public T getIfAvailable() {
            return null;
        }

        @Override
        public T getIfUnique() {
            return null;
        }

        @Override
        public T getObject() {
            return null;
        }
    }

    private static class SingleObjectProvider<T> extends EmptyObjectProvider<T> {

        private final T value;

        private SingleObjectProvider(T value) {
            this.value = value;
        }

        @Override
        public T getIfAvailable() {
            return value;
        }

        @Override
        public T getIfUnique() {
            return value;
        }

        @Override
        public T getObject() {
            return value;
        }
    }
}
