package com.bolt.workbench.backend.modules.chat.application.react.observation;

import com.bolt.workbench.backend.modules.chat.application.react.state.AgentObservationBatch;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 收口 observation POST 请求的应用层输入，避免 service 直接依赖控制器 DTO。
 */
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentObservationSubmitCommand {

    private String runId;
    private AgentObservationBatch observationBatch;
}
