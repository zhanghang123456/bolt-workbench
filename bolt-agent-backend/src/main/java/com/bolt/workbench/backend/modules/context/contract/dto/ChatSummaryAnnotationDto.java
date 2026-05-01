package com.bolt.workbench.backend.modules.context.contract.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 保持旧 `chatSummary` annotation 字段名完全兼容，避免前端解析字段漂移。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class ChatSummaryAnnotationDto {

    private String type;
    private String summary;
    private String chatId;
}
