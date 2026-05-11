package com.bolt.workbench.backend.modules.model.api.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 把能力校验结果作为可选附加信息返回，兼容旧前端忽略新字段的行为。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ModelCapabilityValidationDto {

    private List<ModelCapabilityIssueDto> warnings;
    private List<ModelCapabilityIssueDto> violations;
}
