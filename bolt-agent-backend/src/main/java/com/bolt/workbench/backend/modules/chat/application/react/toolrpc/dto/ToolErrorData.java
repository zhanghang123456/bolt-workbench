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
public class ToolErrorData {

    private String commandId;
    private String runId;
    private Integer stepIndex;
    private String toolCallId;
    private String toolName;
    private String errorCode;
    private String summary;
    private String command;
    private String filePath;
    private String content;
    private String stdoutTail;
    private String stderrTail;
    private Integer exitCode;
    private Long durationMs;
    private Integer bytes;
    private Integer lines;
    private String sha256;
    private String effectiveCwd;
    @Builder.Default
    private List<String> failedFiles = List.of();
    private String reason;
}
