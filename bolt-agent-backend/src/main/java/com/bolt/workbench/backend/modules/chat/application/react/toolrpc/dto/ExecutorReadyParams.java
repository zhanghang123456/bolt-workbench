package com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ExecutorReadyParams {

    private Integer protocolVersion;
    private String runId;
    private String executorId;
    @Builder.Default
    private List<String> supportedTools = List.of();
    private Integer heartbeatIntervalMs;
    private String clientTimestamp;
    private RuntimeInfo runtime;

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RuntimeInfo {
        private String kind;
    }
}
