package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import com.bolt.workbench.backend.modules.chat.application.react.loop.ReActExecutionContext;
import com.bolt.workbench.backend.modules.chat.application.tool.ToolCallFailureResult;
import com.bolt.workbench.backend.modules.llm.domain.LlmToolCall;
import java.util.List;
import java.util.Map;

public interface ToolCommandDispatcher {

    ToolCommandDispatchResult dispatch(
            ReActExecutionContext context,
            int stepIndex,
            List<LlmToolCall> toolCalls,
            Map<String, ToolCallFailureResult> syntheticFailures);
}
