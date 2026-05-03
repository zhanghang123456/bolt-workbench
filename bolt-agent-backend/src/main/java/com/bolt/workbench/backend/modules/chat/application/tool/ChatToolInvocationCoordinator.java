package com.bolt.workbench.backend.modules.chat.application.tool;

import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.domain.tool.ChatToolInvocation;
import reactor.core.publisher.Flux;

/**
 * 预留工具调用协调边界，当前只冻结与 Chat 主链路交互的最小接口。
 */
public interface ChatToolInvocationCoordinator {

    /**
     * 协调单次工具调用产生的流式事件，暂不绑定任何 MCP 或外部工具实现。
     */
    Flux<StreamEventDto> coordinate(ChatExecutionCommand command, ChatToolInvocation invocation);
}
