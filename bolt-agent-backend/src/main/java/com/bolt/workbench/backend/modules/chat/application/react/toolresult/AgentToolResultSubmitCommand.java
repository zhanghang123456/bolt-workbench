package com.bolt.workbench.backend.modules.chat.application.react.toolresult;

import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultBatch;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 收口 tool-results POST 请求的应用层输入，避免 service 直接依赖控制器 DTO。
 */
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentToolResultSubmitCommand {

    private String runId;
    private AgentToolResultBatch toolResultBatch;
}
