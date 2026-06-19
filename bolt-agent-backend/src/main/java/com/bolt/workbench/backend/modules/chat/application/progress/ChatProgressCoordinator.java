package com.bolt.workbench.backend.modules.chat.application.progress;

import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import com.bolt.workbench.backend.modules.chat.domain.streamphase.ChatStreamPhase;

/**
 * 负责构造聊天进度事件。
 */
public interface ChatProgressCoordinator {

    /**
     * 根据阶段、状态和文案构造进度事件。
     */
    StreamEventDto createProgressEvent(String traceId, ChatStreamPhase phase, String status, Integer order, String message);
}
