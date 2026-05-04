package com.bolt.workbench.backend.modules.chat.api.dto;

import com.bolt.workbench.backend.modules.context.contract.dto.WorkspaceFileInputDto;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * 接住 `/api/chat` 旧前端请求体的最小兼容字段集合，不在 DTO 阶段混入业务归一化。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class ChatRequestDto extends ChatUnknownFieldsAwareDto {

    private List<ChatMessageDto> messages;
    private Map<String, WorkspaceFileInputDto> files;
    private String promptId;
    private Boolean contextOptimization;
    private ChatModeDto chatMode;
    private ChatDesignSchemeDto designScheme;
    private ChatSupabaseConnectionDto supabase;
    private Integer maxLLMSteps;
    private Map<String, String> apiKeys;

    /**
     * 2.2 新增可选 conversationId；旧请求不传时仍按旧协议自动创建 conversation。
     */
    private String conversationId;

    /**
     * 兼容新结构化输入字段，但不把它们视为旧 `/api/chat` 的冻结必填事实。
     */
    private String model;
    private Object provider;
    private Object metadata;
    private ChatRuntimeOptionsDto runtimeOptions;
}
