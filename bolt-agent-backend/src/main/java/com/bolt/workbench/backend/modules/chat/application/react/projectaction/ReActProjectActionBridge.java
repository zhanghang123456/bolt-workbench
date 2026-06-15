package com.bolt.workbench.backend.modules.chat.application.react.projectaction;

import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;

public interface ReActProjectActionBridge {

    ReActProjectActionSession open(String traceId, String runId, ChatExecutionState executionState);
}
