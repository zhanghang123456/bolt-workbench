package com.bolt.workbench.backend.modules.chat.application.react.observation;

import com.bolt.workbench.backend.modules.chat.application.react.state.AgentObservationAcceptResult;

/**
 * observation 回传入口只负责幂等校验、步进匹配与运行态投递。
 */
public interface AgentObservationIngestService {

    /**
     * 接收单批 observation，并返回是否重复以及当前 step 的四态结果。
     */
    AgentObservationAcceptResult ingest(AgentObservationSubmitCommand command);
}
