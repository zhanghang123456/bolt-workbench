package com.bolt.workbench.backend.modules.chat.infrastructure.tool;

import com.bolt.workbench.backend.modules.chat.domain.tool.ChatToolInvocation;

/**
 * 定义聊天工具调用的基础设施接口。
 */
public interface ChatToolGateway {

    /**
     * 执行一次工具调用。
     */
    Object execute(ChatToolInvocation invocation);
}
