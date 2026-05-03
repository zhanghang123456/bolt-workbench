package com.bolt.workbench.backend.modules.chat.api.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * 宽松承接旧消息 part 结构，兼容文本、文件、工具调用和未知对象载荷。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class ChatMessagePartDto extends ChatUnknownFieldsAwareDto {

    private String type;
    private String text;

    @JsonAlias("mime_type")
    private String mimeType;

    private Object data;

    @JsonAlias("tool_invocation")
    private Object toolInvocation;
}
