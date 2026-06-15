package com.bolt.workbench.backend.modules.chat.application.invocation;

import com.bolt.workbench.backend.modules.chat.application.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import java.util.List;

public interface ChatLlmInvocationPreparer {

    LlmCallApplicationService.PreparedExecution prepareStreamingExecution(
            ChatExecutionCommand command,
            String contextBuffer,
            ChatExecutionState executionState,
            List<ChatMessage> messages);
}
