package com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ExecutorReadyResult {

    private String status;
    private Integer protocolVersion;
    private String runId;
    private String executorId;
    private Integer serverHeartbeatTimeoutMs;
    private String registeredAt;
}
