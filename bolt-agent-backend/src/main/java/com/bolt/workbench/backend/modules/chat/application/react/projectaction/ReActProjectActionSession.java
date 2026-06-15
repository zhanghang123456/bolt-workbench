package com.bolt.workbench.backend.modules.chat.application.react.projectaction;

import com.bolt.workbench.backend.modules.chat.application.tool.ToolCallFailureResult;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent;
import java.util.List;

public interface ReActProjectActionSession {

    List<ChatStreamEvent> onLlmStreamEvent(LlmStreamEvent event);

    ToolCallFailureResult takeAutoObservationFailure(LlmStreamEvent event);
}
