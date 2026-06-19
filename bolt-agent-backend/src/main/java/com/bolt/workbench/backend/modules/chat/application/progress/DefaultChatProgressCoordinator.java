package com.bolt.workbench.backend.modules.chat.application.progress;

import com.bolt.workbench.backend.contract.dto.stream.ProgressEventDto;
import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import com.bolt.workbench.backend.modules.chat.domain.streamphase.ChatStreamPhase;
import java.time.Instant;
import org.springframework.stereotype.Component;

/**
 * 默认的聊天进度事件构造器。
 */
@Component
public class DefaultChatProgressCoordinator implements ChatProgressCoordinator {

    /**
     * 使用传入的阶段、状态、顺序和文案创建进度事件。
     */
    @Override
    public StreamEventDto createProgressEvent(
            String traceId,
            ChatStreamPhase phase,
            String status,
            Integer order,
            String message) {
        String label = phase == null ? null : phase.getValue();
        return new ProgressEventDto(traceId, Instant.now(), label, status, message, order);
    }
}
