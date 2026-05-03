package com.bolt.workbench.backend.modules.chat.infrastructure.tool;

import com.bolt.workbench.backend.modules.chat.domain.tool.ChatToolInvocation;

/**
 * 预留工具基础设施接入边界，避免应用层直接依赖外部工具实现细节。
 */
public interface ChatToolGateway {

    /**
     * 执行一次工具调用占位，返回值与异常语义在后续接入真实工具时补齐。
     */
    Object execute(ChatToolInvocation invocation);
}
