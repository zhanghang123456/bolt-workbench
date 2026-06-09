package com.bolt.workbench.backend.modules.chat.api.dto.toolresult;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * tool-results POST 响应只返回幂等确认与 step 四态，便于前端做轻量收口。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChatToolResultResponseDto {

    private String runId;
    private Integer stepIndex;
    private String submissionId;
    private boolean duplicate;
    private String stepStatus;
    private String stopReason;
}
