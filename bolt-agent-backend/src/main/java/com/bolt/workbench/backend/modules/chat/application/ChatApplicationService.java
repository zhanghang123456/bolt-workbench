package com.bolt.workbench.backend.modules.chat.application;

import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import com.bolt.workbench.backend.modules.chat.application.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import reactor.core.publisher.Flux;

/**
 * 对 API 层暴露流式聊天入口。
 */
public interface ChatApplicationService {

    /**
     * 返回 `StreamEventDto` 事件流。
     */
    Flux<StreamEventDto> stream(ChatExecutionCommand command);

    /**
     * 返回 `ChatStreamEvent` 事件流。
     */
    Flux<ChatStreamEvent> streamV2(ChatExecutionCommand command);

}
