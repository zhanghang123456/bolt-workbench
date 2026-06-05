package com.bolt.workbench.backend.modules.chat.application.react.state;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 归一化单条 observation 结果，既保留原始字段也给后续裁剪摘要使用。
 */
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentObservationResult {

    private String actionId;
    private String status;
    private String summary;
    private String toolName;
    private Integer exitCode;
    private String stdoutPreview;
    private String stderrPreview;
    private List<String> writtenFiles;
    private Boolean truncated;
    private String errorCode;
    private String errorMessage;
}
