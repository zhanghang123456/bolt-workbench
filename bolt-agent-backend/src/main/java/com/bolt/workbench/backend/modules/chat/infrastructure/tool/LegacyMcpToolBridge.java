package com.bolt.workbench.backend.modules.chat.infrastructure.tool;

import com.bolt.workbench.backend.modules.chat.domain.tool.ChatToolInvocation;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 预留 legacy MCP 适配入口，当前只返回最小占位结果，不参与主聊天流程。
 */
@Component
public class LegacyMcpToolBridge implements ChatToolGateway {

    /**
     * 第一阶段不执行真实 MCP，只回显最小结构，便于后续接入时复用同一边界。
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
