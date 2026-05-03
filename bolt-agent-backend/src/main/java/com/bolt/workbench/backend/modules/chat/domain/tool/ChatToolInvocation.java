package com.bolt.workbench.backend.modules.chat.domain.tool;

import java.util.LinkedHashMap;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 表达单次工具调用的最小语义，后续可在不破坏边界的前提下补充审批与结果信息。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChatToolInvocation {

    private String toolCallId;
    private String toolName;
    private Map<String, Object> arguments = new LinkedHashMap<>();
}
