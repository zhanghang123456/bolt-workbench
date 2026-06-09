package com.bolt.workbench.backend.modules.chat.api.dto.toolresult;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * tool-results POST 请求 DTO 只承载共享协议，不把运行态和错误映射逻辑塞进 API 层。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class ChatToolResultRequestDto {

    private Integer stepIndex;
    private String submissionId;
    private List<ChatToolResultItemDto> toolResults;
    private Map<String, Object> workspaceSnapshot;
    private Map<String, Object> previewState;
    private String clientTimestamp;
}
