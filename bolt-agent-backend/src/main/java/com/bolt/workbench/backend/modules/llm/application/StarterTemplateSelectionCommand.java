package com.bolt.workbench.backend.modules.llm.application;

import com.bolt.workbench.backend.common.dto.RequestContext;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 收敛 starter template 选择接口的最小输入，避免新接口再暴露 legacy llm DTO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StarterTemplateSelectionCommand {

    private RequestContext requestContext;
    private String message;
    private String model;
    private String providerName;
}
