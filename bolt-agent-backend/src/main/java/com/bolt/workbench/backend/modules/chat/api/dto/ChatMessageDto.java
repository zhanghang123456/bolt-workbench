package com.bolt.workbench.backend.modules.chat.api.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * 保持旧消息体的多形态内容结构，避免发送额外字段时丢失上下文。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class ChatMessageDto extends ChatUnknownFieldsAwareDto {

    private String id;
    private String role;
    private Object content;
    private List<ChatMessagePartDto> parts;
    private List<Object> annotations;

    @JsonAlias("experimental_attachments")
    private List<Object> experimentalAttachments;
}
