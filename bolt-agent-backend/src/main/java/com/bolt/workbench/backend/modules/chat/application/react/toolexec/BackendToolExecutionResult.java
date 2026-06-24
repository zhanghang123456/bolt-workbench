package com.bolt.workbench.backend.modules.chat.application.react.toolexec;

import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolCallSnapshot;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultBatch;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import java.util.List;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class BackendToolExecutionResult {

    @Builder.Default
    private List<AgentToolCallSnapshot> toolSnapshots = List.of();
    @Builder.Default
    private List<ChatStreamEvent> streamEvents = List.of();
    private AgentToolResultBatch toolResultBatch;
}
