package com.bolt.workbench.backend.modules.chat.application;

import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import reactor.core.publisher.Flux;

/**
 * 对 API 层暴露统一流式聊天入口，后续由应用服务实现串联各子能力。
 */
public interface ChatApplicationService {

    /**
     * 接收归一化后的执行命令并返回流式事件骨架，不在此阶段落具体流程。
     */
    Flux<StreamEventDto> stream(ChatExecutionCommand command);
}
