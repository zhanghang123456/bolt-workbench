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
public class ToolCancelParams {

    private String runId;
    @Builder.Default
    private List<String> commandIds = List.of();
    private String reason;
}
