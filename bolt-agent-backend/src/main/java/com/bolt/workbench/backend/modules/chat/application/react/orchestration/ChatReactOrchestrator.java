package com.bolt.workbench.backend.modules.chat.application.react.orchestration;

import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import reactor.core.publisher.Flux;

/**
 * 在 `modules/chat/application/react/**` 内承载 ReAct 主循环，避免编排细节继续堆回默认 chat 服务。
 */
public interface ChatReactOrchestrator {

    /**
     * 根据上下文执行多 step ReAct 流，并在 observation 到达后继续推进同一 ChatRun。
     */
    Flux<ChatStreamEvent> orchestrate(ChatReactExecutionContext context);
}
