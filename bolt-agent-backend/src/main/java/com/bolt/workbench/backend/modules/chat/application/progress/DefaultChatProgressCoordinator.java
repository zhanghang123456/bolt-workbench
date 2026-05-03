package com.bolt.workbench.backend.modules.chat.application.progress;

import com.bolt.workbench.backend.contract.dto.stream.ProgressEventDto;
import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import com.bolt.workbench.backend.modules.chat.domain.streamphase.ChatStreamPhase;
import java.time.Instant;
import org.springframework.stereotype.Component;

/**
 * 集中生成 legacy progress 事件，避免阶段标签和顺序号在不同调用点分叉。
 */
@Component
public class DefaultChatProgressCoordinator implements ChatProgressCoordinator {

    /**
     * 这里显式传入 status 与 order，保证假流能严格复现旧协议顺序。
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
