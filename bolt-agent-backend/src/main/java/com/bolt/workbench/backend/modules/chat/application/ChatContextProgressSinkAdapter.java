package com.bolt.workbench.backend.modules.chat.application;

import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import com.bolt.workbench.backend.modules.chat.application.progress.ChatProgressCoordinator;
import com.bolt.workbench.backend.modules.chat.domain.streamphase.ChatStreamPhase;
import com.bolt.workbench.backend.modules.context.application.ContextProgressSink;
import java.util.ArrayList;
import java.util.List;

/**
 * 将 Context 模块的进度回调适配为 chat 流事件，保持 Context 与 transport 写流解耦。
 */
public class ChatContextProgressSinkAdapter implements ContextProgressSink {

    private final String traceId;
    private final ChatProgressCoordinator chatProgressCoordinator;
    private final List<StreamEventDto> emittedEvents = new ArrayList<>();

    public ChatContextProgressSinkAdapter(String traceId, ChatProgressCoordinator chatProgressCoordinator) {
        this.traceId = traceId;
        this.chatProgressCoordinator = chatProgressCoordinator;
    }

    /**
     * 按契约固定 summary/context 的顺序号，避免上游业务逻辑再手写魔法数字。
     */
    @Override
    public void emit(ContextProgressUpdate update) {
        if (update == null) {
            return;
        }
        emittedEvents.add(chatProgressCoordinator.createProgressEvent(
                traceId,
                new ChatStreamPhase(update.label()),
                update.status(),
                resolveOrder(update.label(), update.status()),
                update.message()));
    }

    public List<StreamEventDto> getEmittedEvents() {
        return List.copyOf(emittedEvents);
    }

    private Integer resolveOrder(String label, String status) {
        if ("summary".equals(label)) {
            return "complete".equals(status) ? 2 : 1;
        }
        if ("context".equals(label)) {
            return "complete".equals(status) ? 4 : 3;
        }
        return null;
    }
}
