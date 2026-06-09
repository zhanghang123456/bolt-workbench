package com.bolt.workbench.backend.modules.llm.application;

import com.bolt.workbench.backend.common.dto.RequestContext;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 表达新 prompt enhancement 专用接口输入，只保留 prompt/model/provider 三个业务字段。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PromptEnhanceCommand {

    private RequestContext requestContext;
    private String prompt;
    private String model;
    private String providerName;
}
