package com.bolt.workbench.backend.modules.chat.domain.tool;

import java.util.LinkedHashMap;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 表示一次工具调用请求。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChatToolInvocation {

    private String toolCallId;
    private String toolName;
    private Map<String, Object> arguments = new LinkedHashMap<>();
}
