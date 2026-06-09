package com.bolt.workbench.backend.modules.chat.application.react.toolresult;

import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultAcceptResult;

/**
 * tool result 回传入口只负责幂等校验、步进匹配与运行态投递。
 */
public interface AgentToolResultIngestService {

    /**
     * 接收单批 tool results，并返回是否重复以及当前 step 的四态结果。
     */
    AgentToolResultAcceptResult ingest(AgentToolResultSubmitCommand command);
}
