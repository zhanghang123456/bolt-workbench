package com.bolt.workbench.backend.modules.chat.api.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * 表示 `/api/chat` 请求体的反序列化结果。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class ChatRequestDto extends ChatUnknownFieldsAwareDto {

    private List<ChatMessageDto> messages;
    private ChatDesignSchemeDto designScheme;
    private ChatSupabaseConnectionDto supabase;
    private Integer maxLLMSteps;

    /**
     * 当前请求关联的 conversationId。
     */
    private String conversationId;

    /**
     * 透传请求中的模型和 provider 选择。
     */
    private String model;
    private Object provider;
}
