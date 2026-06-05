package com.bolt.workbench.backend.modules.chat.application.react.observation;

import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.modules.chat.application.react.dispatch.AgentObservationFeedbackAssembler;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentObservationAcceptResult;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSession;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSessionRegistry;
import static com.bolt.workbench.backend.common.exception.BizGuards.requireNonNull;
import static com.bolt.workbench.backend.common.exception.BizGuards.requireText;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 默认 observation ingest 服务通过 session registry 驱动步进，不直接操作 `/api/chat` SSE writer。
 */
@Service
@RequiredArgsConstructor
public class DefaultAgentObservationIngestService implements AgentObservationIngestService {

    private final AgentRunSessionRegistry agentRunSessionRegistry;
    private final AgentObservationFeedbackAssembler agentObservationFeedbackAssembler;

    /**
     * 入站时先校验 runId 与 observationBatch，再把裁剪摘要和原始结果一并交给当前 run session。
     */
    @Override
    public AgentObservationAcceptResult ingest(AgentObservationSubmitCommand command) {
        requireNonNull(command, "command is required");
        String runId = requireText(command.getRunId(), "runId is required").trim();
        AgentRunSession session = agentRunSessionRegistry.find(runId)
                .orElseThrow(() -> new InvalidRequestException("chat run session not found"));
        String observationFeedback = agentObservationFeedbackAssembler.assemble(requireNonNull(
                command.getObservationBatch(),
                "observationBatch is required"));
        return session.acceptObservation(command.getObservationBatch(), observationFeedback);
    }
}
