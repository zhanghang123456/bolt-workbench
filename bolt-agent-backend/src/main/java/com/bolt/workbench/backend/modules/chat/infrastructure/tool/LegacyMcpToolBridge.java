package com.bolt.workbench.backend.modules.chat.infrastructure.tool;

import com.bolt.workbench.backend.modules.chat.domain.tool.ChatToolInvocation;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 返回占位工具执行结果的 `ChatToolGateway` 实现。
 */
@Component
public class LegacyMcpToolBridge implements ChatToolGateway {

    /**
     * 返回包含工具调用基础信息的占位结果。
     */
    @Override
    public Object execute(ChatToolInvocation invocation) {
        Map<String, Object> placeholder = new LinkedHashMap<>();
        placeholder.put("toolCallId", invocation == null ? null : invocation.getToolCallId());
        placeholder.put("toolName", invocation == null ? null : invocation.getToolName());
        placeholder.put("status", "noop");
        return placeholder;
    }
}
