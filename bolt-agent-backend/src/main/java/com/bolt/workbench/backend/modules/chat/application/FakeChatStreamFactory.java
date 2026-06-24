package com.bolt.workbench.backend.modules.chat.application;

import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import com.bolt.workbench.backend.modules.chat.application.progress.ChatProgressCoordinator;
import com.bolt.workbench.backend.modules.chat.domain.streamphase.ChatStreamPhase;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

/**
 * 生成本地协议回放所需的固定假流。
 */
@Component
@RequiredArgsConstructor
public class FakeChatStreamFactory {

    private static final ChatStreamPhase RESPONSE_PHASE = new ChatStreamPhase("response");
    private static final String RESPONSE_IN_PROGRESS = "Generating Response";
    private static final String RESPONSE_COMPLETE = "Response Generated";

    private static final String FAKE_MESSAGE = "Fake protocol replay content";

    private final ChatStreamEventMapper chatStreamEventMapper;
    private final ChatProgressCoordinator chatProgressCoordinator;

    /**
     * 输出最小必需事件序列；假流只保留当前 typed SSE v2 最小事件集。
     */
    public Flux<StreamEventDto> create(ChatExecutionCommand command) {
        String traceId = command == null || command.getRequestContext() == null
                ? null
                : command.getRequestContext().getTraceId();
        List<StreamEventDto> events = List.of(
                chatProgressCoordinator.createProgressEvent(traceId, RESPONSE_PHASE, "in-progress", 5, RESPONSE_IN_PROGRESS),
                chatStreamEventMapper.token(traceId, FAKE_MESSAGE),
                chatStreamEventMapper.usage(traceId, 24, 42, 66),
                chatProgressCoordinator.createProgressEvent(traceId, RESPONSE_PHASE, "complete", 6, RESPONSE_COMPLETE),
                chatStreamEventMapper.done(traceId, "stop", 24, 42, 66));
        return Flux.fromIterable(events);
    }
}
