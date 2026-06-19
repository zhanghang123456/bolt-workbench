package com.bolt.workbench.backend.modules.chat.infrastructure.tool;

import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import com.bolt.workbench.backend.modules.chat.application.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.tool.ChatToolInvocationCoordinator;
import com.bolt.workbench.backend.modules.chat.domain.tool.ChatToolInvocation;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

/**
 * 返回空事件流的默认工具协调器。
 */
@Component
public class NoopToolInvocationCoordinator implements ChatToolInvocationCoordinator {

    /**
     * 忽略工具调用并返回空事件流。
     */
    @Override
    public Flux<StreamEventDto> coordinate(ChatExecutionCommand command, ChatToolInvocation invocation) {
        return Flux.empty();
    }
}
