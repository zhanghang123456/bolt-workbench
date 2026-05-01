package com.bolt.workbench.backend.modules.context.application;

import com.bolt.workbench.backend.common.dto.ProviderConfigRefDto;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.context.domain.CodeContextBuffer;
import com.bolt.workbench.backend.modules.context.domain.ContextMessage;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFileIndex;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 承载文件选择链路的输入，统一收口消息、文件索引与旧 code context。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FileContextSelectionCommand {

    private RequestContext requestContext;
    private ModelSelection modelSelection;
    private String providerName;
    private LlmExecutionOptions options;
    private Map<String, String> requestBodyApiKeys;
    private ProviderConfigRefDto providerConfig;
    private List<ContextMessage> sanitizedMessages;
    private WorkspaceFileIndex workspaceFileIndex;
    private String summary;
    private CodeContextBuffer currentCodeContextBuffer;
    private Integer maxContextFiles;
}
