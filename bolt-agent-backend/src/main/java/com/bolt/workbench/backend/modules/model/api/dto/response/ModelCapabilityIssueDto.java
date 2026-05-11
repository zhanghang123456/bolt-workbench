package com.bolt.workbench.backend.modules.model.api.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 统一承载 warning/violation 的单条详情，便于前端按字段提示但不影响旧消费方。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ModelCapabilityIssueDto {

    private String code;
    private String fieldName;
    private String message;
    private Object requiredValue;
    private Object actualValue;
}
