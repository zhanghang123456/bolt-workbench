package com.bolt.workbench.backend.modules.chat.domain.mode;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 用值对象承载 chatMode 原始语义，避免在骨架阶段提前固化枚举全集。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChatMode {

    public static final String DEFAULT_VALUE = "build";

    private String value;

    /**
     * 缺省 Chat 主链路沿用前端默认 build 模式，兼容旧请求未显式传 chatMode 的场景。
     */
    public static ChatMode defaultMode() {
        return new ChatMode(DEFAULT_VALUE);
    }

    /**
     * 在落库和跨模块透传前统一收口空值，避免各调用点自行选择不同默认语义。
     */
    public static String resolveValue(ChatMode chatMode) {
        return chatMode == null || chatMode.getValue() == null || chatMode.getValue().isBlank()
                ? DEFAULT_VALUE
                : chatMode.getValue();
    }
}
