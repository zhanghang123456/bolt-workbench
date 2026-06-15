package com.bolt.workbench.backend.modules.chat.application.react.projectaction;

import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionV2Emitter;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.application.tool.ToolCallFailureResult;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEventType;
import com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

@Service
public class DefaultReActProjectActionBridge implements ReActProjectActionBridge {

    private final ObjectProvider<ProjectActionV2Emitter> projectActionV2EmitterProvider;

    public DefaultReActProjectActionBridge(ObjectProvider<ProjectActionV2Emitter> projectActionV2EmitterProvider) {
        this.projectActionV2EmitterProvider = projectActionV2EmitterProvider;
    }

    @Override
    public ReActProjectActionSession open(String traceId, String runId, ChatExecutionState executionState) {
        ProjectActionV2Emitter emitter = projectActionV2EmitterProvider.getIfAvailable();
        if (emitter == null) {
            return new NoopReActProjectActionSession();
        }
        return new DefaultReActProjectActionSession(
                emitter.openSession(traceId, runId),
                executionState);
    }

    private static class DefaultReActProjectActionSession implements ReActProjectActionSession {

        private final ProjectActionV2Emitter.Session delegate;
        private final ChatExecutionState executionState;

        private DefaultReActProjectActionSession(
                ProjectActionV2Emitter.Session delegate,
                ChatExecutionState executionState) {
            this.delegate = delegate;
            this.executionState = executionState;
        }

        @Override
        public List<ChatStreamEvent> onLlmStreamEvent(LlmStreamEvent event) {
            if (event == null || event.getType() == null) {
                return List.of();
            }
            List<ChatStreamEvent> events = switch (event.getType()) {
                case TOOL_CALL_ARGUMENTS_DELTA -> delegate.onArgumentsDelta(event);
                case TOOL_CALL_COMPLETED -> delegate.onToolCallCompleted(event);
                default -> List.of();
            };
            recordNativeProjectActionSummary(events);
            return events;
        }

        @Override
        public ToolCallFailureResult takeAutoObservationFailure(LlmStreamEvent event) {
            if (event == null || event.getType() != LlmStreamEvent.Type.TOOL_CALL_COMPLETED) {
                return null;
            }
            return delegate.takeLastFailure().orElse(null);
        }

        private void recordNativeProjectActionSummary(List<ChatStreamEvent> projectActionEvents) {
            if (executionState == null || projectActionEvents == null || projectActionEvents.isEmpty()) {
                return;
            }
            for (ChatStreamEvent projectActionEvent : projectActionEvents) {
                if (projectActionEvent == null || projectActionEvent.getType() == null || projectActionEvent.getData() == null) {
                    continue;
                }
                if (projectActionEvent.getType() == ChatStreamEventType.PROJECT_ACTION_FILE_CLOSED) {
                    Object normalizedFilePath = projectActionEvent.getData().get("normalizedFilePath");
                    executionState.recordNativeWrittenFile(
                            normalizedFilePath == null ? null : String.valueOf(normalizedFilePath));
                    continue;
                }
                if (projectActionEvent.getType() == ChatStreamEventType.PROJECT_ACTION_COMMAND_REQUESTED) {
                    Object command = projectActionEvent.getData().get("command");
                    executionState.recordNativeCommandAction(command == null ? null : String.valueOf(command));
                }
            }
        }
    }

    private static class NoopReActProjectActionSession implements ReActProjectActionSession {

        @Override
        public List<ChatStreamEvent> onLlmStreamEvent(LlmStreamEvent event) {
            return List.of();
        }

        @Override
        public ToolCallFailureResult takeAutoObservationFailure(LlmStreamEvent event) {
            return null;
        }
    }
}
