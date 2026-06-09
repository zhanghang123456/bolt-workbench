package com.bolt.workbench.backend.modules.chat.application.command;

import com.bolt.workbench.backend.common.dto.ProviderConfigRefDto;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.chat.api.dto.ChatSupabaseConnectionDto;
import com.bolt.workbench.backend.modules.chat.domain.continuation.ChatContinuationPolicy;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import java.util.List;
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
    private String providerName;
    private ModelSelection modelSelection;
    private ProviderConfigRefDto providerConfig;
    private Object designScheme;
    private ChatSupabaseConnectionDto supabaseConnection;
    private Integer maxLlmSteps;
    private Integer maxResponseSegments;
    private Boolean enableContinuation;
    private Boolean enableToolCalls;
    private String summary;
    private String messageSliceId;
    private ChatContinuationPolicy continuationPolicy;
}
