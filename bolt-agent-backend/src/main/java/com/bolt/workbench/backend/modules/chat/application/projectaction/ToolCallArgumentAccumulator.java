package com.bolt.workbench.backend.modules.chat.application.projectaction;

import com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 按 provider toolCallId / index 聚合 tool arguments delta。
 * 聚合状态仅在单次 streamV2 请求内存在，不落库也不进入前端事件。
 */
public class ToolCallArgumentAccumulator {

    private final Map<String, State> states = new LinkedHashMap<>();

    /**
     * 追加一段 arguments delta，并返回该 tool call 的当前聚合状态。
     */
    public State append(LlmStreamEvent event) {
        State state = stateFor(event);
        if (state.closed || state.failed) {
            mergeMetadata(state, event);
            return state;
        }
        if (event != null && event.getArgumentsDelta() != null) {
            state.argumentsBuilder.append(event.getArgumentsDelta());
        }
        mergeMetadata(state, event);
        return state;
    }

    /**
     * 获取 tool call 完成时的聚合状态；若此前未见 delta，也会创建空状态用于错误处理。
     */
    public State complete(LlmStreamEvent event) {
        State state = stateFor(event);
        mergeMetadata(state, event);
        state.completed = true;
        return state;
    }

    /**
     * 按首次出现顺序暴露当前 tool call 状态，供上层串行 flush 已累计但尚未发射的文件。
     */
    public List<State> statesInOrder() {
        return new ArrayList<>(states.values());
    }

    private State stateFor(LlmStreamEvent event) {
        String key = keyOf(event);
        return states.computeIfAbsent(key, ignored -> new State(key));
    }

    private String keyOf(LlmStreamEvent event) {
        if (event != null && event.getToolCallId() != null && !event.getToolCallId().isBlank()) {
            return "id:" + event.getToolCallId();
        }
        Integer index = event == null ? null : event.getToolCallIndex();
        return "index:" + (index == null ? 0 : index);
    }

    private void mergeMetadata(State state, LlmStreamEvent event) {
        if (state == null || event == null) {
            return;
        }
        if (event.getToolCallId() != null && !event.getToolCallId().isBlank()) {
            state.toolCallId = event.getToolCallId();
        }
        if (event.getToolCallIndex() != null) {
            state.toolCallIndex = event.getToolCallIndex();
        }
        if (event.getToolName() != null && !event.getToolName().isBlank()) {
            state.toolName = event.getToolName();
        }
    }

    /** 单个 tool call 的聚合与发射进度。 */
    public static class State {
        private final String key;
        private final StringBuilder argumentsBuilder = new StringBuilder();
        private String toolCallId;
        private Integer toolCallIndex;
        private String toolName;
        private boolean artifactOpened;
        private boolean fileOpened;
        private boolean closed;
        private boolean failed;
        private boolean completed;
        private int emittedContentChars;

        private State(String key) {
            this.key = key;
        }

        public String getKey() {
            return key;
        }

        public String getArgumentsJson() {
            return argumentsBuilder.toString();
        }

        public String getActionId() {
            return toolCallId == null || toolCallId.isBlank() ? key.replace(':', '-') : toolCallId;
        }

        public String getToolCallId() {
            return toolCallId;
        }

        public String getToolName() {
            return toolName;
        }

        public boolean isArtifactOpened() {
            return artifactOpened;
        }

        public void markArtifactOpened() {
            this.artifactOpened = true;
        }

        public boolean isFileOpened() {
            return fileOpened;
        }

        public void markFileOpened() {
            this.fileOpened = true;
        }

        public boolean isClosed() {
            return closed;
        }

        public void markClosed() {
            this.closed = true;
        }

        public boolean isFailed() {
            return failed;
        }

        public void markFailed() {
            this.failed = true;
        }

        public boolean isCompleted() {
            return completed;
        }

        public int getEmittedContentChars() {
            return emittedContentChars;
        }

        public void setEmittedContentChars(int emittedContentChars) {
            this.emittedContentChars = emittedContentChars;
        }
    }
}
