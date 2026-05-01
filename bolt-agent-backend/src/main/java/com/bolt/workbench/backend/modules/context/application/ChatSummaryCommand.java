package com.bolt.workbench.backend.modules.context.application;

import com.bolt.workbench.backend.common.dto.ProviderConfigRefDto;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.context.domain.ContextMessage;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 承载 chat summary 生成所需的消息、模型与凭证透传信息，避免 Context 模块直接依赖 HTTP 层对象。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatSummaryCommand {

    private RequestContext requestContext;
    private ModelSelection modelSelection;
    private String providerName;
    private LlmExecutionOptions options;
    private Map<String, String> requestBodyApiKeys;
    private ProviderConfigRefDto providerConfig;
    private List<ContextMessage> sanitizedMessages;
}
