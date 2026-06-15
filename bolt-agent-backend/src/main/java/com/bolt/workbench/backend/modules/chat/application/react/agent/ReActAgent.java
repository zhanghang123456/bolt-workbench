package com.bolt.workbench.backend.modules.chat.application.react.agent;

import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultAcceptResult;
import com.bolt.workbench.backend.modules.chat.application.react.toolresult.AgentToolResultSubmitCommand;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import reactor.core.publisher.Flux;

public interface ReActAgent {

    Flux<ChatStreamEvent> run(ReActAgentRequest request);

    AgentToolResultAcceptResult submitToolResults(AgentToolResultSubmitCommand command);
}
