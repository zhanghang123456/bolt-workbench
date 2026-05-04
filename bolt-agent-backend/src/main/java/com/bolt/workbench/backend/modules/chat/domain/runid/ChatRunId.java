package com.bolt.workbench.backend.modules.chat.domain.runid;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 封装一次 Chat 运行实例标识，便于后续串联 stream、usage 与 continuation 状态。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChatRunId {

    private String value;

    /**
     * 持久化主键是 Long 时，通过字符串包装保持现有应用层语义不破坏。
     */
    public static ChatRunId fromLong(Long id) {
        return id == null ? null : new ChatRunId(String.valueOf(id));
    }

    /**
     * 需要访问仓储时再回转 Long，非法格式直接返回 null 交给上层降级处理。
     */
    public Long asLong() {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
