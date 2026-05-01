package com.bolt.workbench.backend.modules.context.application;

import com.bolt.workbench.backend.common.dto.ProviderConfigRefDto;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.context.contract.dto.WorkspaceFileInputDto;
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
 * 承载 ContextPreparation 统一入口所需的消息、文件与模型上下文。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ContextPreparationCommand {

    private RequestContext requestContext;
    private List<ContextMessage> messages;
    private Map<String, WorkspaceFileInputDto> files;
    private ModelSelection modelSelection;
    private String providerName;
    private ProviderConfigRefDto providerConfig;
    private String promptId;
    private Boolean contextOptimization;
    private Integer maxContextFiles;
    private Integer recentMessageWindow;
    private Map<String, String> requestBodyApiKeys;
    private LlmExecutionOptions options;
}
