package com.bolt.workbench.backend.modules.chat.application.react.toolresult;

import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSession;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSessionRegistry;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultAcceptResult;
import static com.bolt.workbench.backend.common.exception.BizGuards.requireNonNull;
import static com.bolt.workbench.backend.common.exception.BizGuards.requireText;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 默认 tool result ingest 服务通过 session registry 驱动步进，不直接操作 `/api/chat` SSE writer。
 */
@Service
@RequiredArgsConstructor
public class DefaultAgentToolResultIngestService implements AgentToolResultIngestService {

    private final AgentRunSessionRegistry agentRunSessionRegistry;

    /**
     * 入站时先校验 runId 与 tool result batch，再把原始结果交给当前 run session。
     */
    @Override
    public AgentToolResultAcceptResult ingest(AgentToolResultSubmitCommand command) {
        requireNonNull(command, "command is required");
        String runId = requireText(command.getRunId(), "runId is required").trim();
        AgentRunSession session = agentRunSessionRegistry.find(runId)
                .orElseThrow(() -> new InvalidRequestException("chat run session not found"));
        return session.acceptToolResults(requireNonNull(
                command.getToolResultBatch(),
                "toolResultBatch is required"));
    }
}
