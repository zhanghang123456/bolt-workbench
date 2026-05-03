package com.bolt.workbench.backend.modules.chat.application.command;

import com.bolt.workbench.backend.common.dto.ProviderConfigRefDto;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.chat.api.dto.ChatSupabaseConnectionDto;
import com.bolt.workbench.backend.modules.chat.domain.continuation.ChatContinuationPolicy;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.chat.domain.mode.ChatMode;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFileMap;
import com.bolt.workbench.backend.modules.model.api.dto.ProviderSettingDto;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderRuntimeConfig;
import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 承载 Chat 主链路的结构化执行输入，把 DTO、文件映射和凭据解析统一收口在边界层。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatExecutionCommand {

    private RequestContext requestContext;
    private List<ChatMessage> messages;
    private WorkspaceFileMap workspaceFiles;
    private String providerName;
    private ModelSelection modelSelection;
    private ProviderConfigRefDto providerConfig;
    private ProviderCredentialContext credentialContext;
    private ProviderRuntimeConfig providerRuntimeConfig;
    private String promptId;
    private Boolean contextOptimization;
    private ChatMode chatMode;
    private Object designScheme;
    private ChatSupabaseConnectionDto supabaseConnection;
    private Integer maxLlmSteps;
    private Integer maxResponseSegments;
    private Boolean enableContinuation;
    private Boolean enableToolCalls;
    private Map<String, String> requestBodyApiKeys;
    private Map<String, ProviderSettingDto> providerSettings;
    private String summary;
    private List<String> contextFiles;
    private String messageSliceId;
    private ChatContinuationPolicy continuationPolicy;
}
