package com.bolt.workbench.backend.modules.chat.application.react.state;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 归一化单条 tool result，既保留原始字段也给后续续步装配使用。
 */
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentToolResultItem {

    private String commandId;
    private String runId;
    private Integer stepIndex;
    private String toolCallId;
    private String status;
    private String summary;
    private String toolName;
    private String command;
    private String filePath;
    private String content;
    private Integer exitCode;
    private Long durationMs;
    private String stdoutTail;
    private String stderrTail;
    private String stdoutPreview;
    private String stderrPreview;
    private String effectiveCwd;
    private Integer bytes;
    private Integer lines;
    private String sha256;
    private List<String> writtenFiles;
    private Boolean truncated;
    private String errorCode;
    private String errorMessage;
}
