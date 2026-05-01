package com.bolt.workbench.backend.modules.llm.application;

import com.bolt.workbench.backend.common.dto.ProviderConfigRefDto;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * 承载 Prompt 增强链路的模型选择与凭证解析输入。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PromptEnhancementCommand {

    private RequestContext requestContext;
    private ModelSelection modelSelection;
    private String providerName;
    private String originalPrompt;
    private LlmExecutionOptions options;
    private Map<String, String> requestBodyApiKeys;
    private ProviderConfigRefDto providerConfig;
}
