package com.bolt.workbench.backend.modules.chat.domain.message;

import java.util.LinkedHashMap;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 表达一条消息中的最小片段结构，兼容旧前端的文本、文件与工具调用 part。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChatMessagePart {

    private String type;
    private String text;
    private String mimeType;
    private Object data;
    private Object toolInvocation;
    private Map<String, Object> extra = new LinkedHashMap<>();
}
