package com.bolt.workbench.backend.modules.chat.application.progress;

import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import com.bolt.workbench.backend.modules.chat.domain.streamphase.ChatStreamPhase;

/**
 * 预留 progress 事件协调边界，后续统一处理旧协议所需的顺序与标签。
 */
public interface ChatProgressCoordinator {

    /**
     * 根据阶段和状态构造 legacy progress 事件，保证顺序与文案由单一组件收口。
     */
    StreamEventDto createProgressEvent(String traceId, ChatStreamPhase phase, String status, Integer order, String message);
}
