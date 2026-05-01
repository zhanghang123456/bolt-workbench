package com.bolt.workbench.backend.modules.context.contract.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 表达 ContextPreparation 的启用状态与降级原因，避免调用方自行推断 disabled 语义。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ContextPreparationMetadataDto {

    private Boolean enabled;
    private String disabledReason;
}
