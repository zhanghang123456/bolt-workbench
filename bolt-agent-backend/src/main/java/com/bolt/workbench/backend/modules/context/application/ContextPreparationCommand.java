package com.bolt.workbench.backend.modules.context.application;

import com.bolt.workbench.backend.common.dto.ProviderConfigRefDto;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversationId;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessageId;
import com.bolt.workbench.backend.modules.chat.domain.runid.ChatRunId;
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
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class ContextPreparationCommand {

    private ChatRunId runId;
    private ChatConversationId conversationId;
    private ChatMessageId requestMessageId;
    private String traceContext;
    private RequestContext requestContext;
    private List<ContextMessage> messages;
    private Map<String, WorkspaceFileInputDto> files;
    private ModelSelection modelSelection;
    private String providerName;
    private ProviderConfigRefDto providerConfig;
    private String chatMode;
    private String promptId;
    private Boolean contextOptimization;
    private Integer maxContextFiles;
    private Integer recentMessageWindow;
    private List<String> lockedFiles;
    private List<String> ignoredPaths;
    private Map<String, String> requestBodyApiKeys;
    private LlmExecutionOptions options;
    private Map<String, Object> runtimeOptions;
    private Map<String, Object> metadata;
}
