package com.bolt.workbench.backend.modules.llm.application;

import com.bolt.workbench.backend.common.dto.ProviderConfigRefDto;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * 承载 LLM 调用在应用层所需的 provider/model 与凭证透传信息。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LlmExecutionCommand {

    private RequestContext requestContext;
    private ModelSelection modelSelection;
    private String providerName;
    private LlmPrompt prompt;
    private LlmExecutionOptions options;
    private Map<String, String> requestBodyApiKeys;
    private ProviderConfigRefDto providerConfig;
}
