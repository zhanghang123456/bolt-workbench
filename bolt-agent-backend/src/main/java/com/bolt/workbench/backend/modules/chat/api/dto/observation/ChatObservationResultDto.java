package com.bolt.workbench.backend.modules.chat.api.dto.observation;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * observation 单条结果 DTO 只承接共享契约字段，不在控制器层引入业务推理。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChatObservationResultDto {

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
