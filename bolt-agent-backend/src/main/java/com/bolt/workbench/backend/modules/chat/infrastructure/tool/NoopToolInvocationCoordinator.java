package com.bolt.workbench.backend.modules.chat.infrastructure.tool;

import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.tool.ChatToolInvocationCoordinator;
import com.bolt.workbench.backend.modules.chat.domain.tool.ChatToolInvocation;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

/**
 * 默认工具协调器保持 noop，确保未接入 MCP 时普通聊天链路完全不受影响。
 */
@Component
public class NoopToolInvocationCoordinator implements ChatToolInvocationCoordinator {

    /**
     * 当前阶段不注册也不执行任何工具调用，只返回空事件流作为安全占位。
     */
    @Override
    public Flux<StreamEventDto> coordinate(ChatExecutionCommand command, ChatToolInvocation invocation) {
        return Flux.empty();
    }
}
