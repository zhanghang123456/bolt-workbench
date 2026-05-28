package com.bolt.workbench.backend.modules.chat.stream;

import java.util.LinkedHashMap;
import java.util.Map;
import lombok.Builder;
import lombok.Singular;
import lombok.Value;

/**
 * Chat typed SSE v2 的后端标准事件，禁止承载 provider raw chunk 或敏感上下文。
 */
@Value
@Builder(toBuilder = true)
public class ChatStreamEvent {

    ChatStreamEventType type;
    @Singular("data")
    Map<String, Object> data;

    /**
     * 构造带 protocolVersion=2 的事件数据，避免调用方遗漏基础契约字段。
     */
    public static ChatStreamEvent of(ChatStreamEventType type, Map<String, Object> data) {
        Map<String, Object> safeData = new LinkedHashMap<>();
        safeData.put("protocolVersion", 2);
        if (data != null) {
            safeData.putAll(data);
        }
        return ChatStreamEvent.builder()
                .type(type)
                .data(safeData)
                .build();
    }
}
