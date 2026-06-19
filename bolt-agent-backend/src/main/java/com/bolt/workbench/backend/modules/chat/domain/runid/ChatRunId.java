package com.bolt.workbench.backend.modules.chat.domain.runid;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 封装一次 Chat 运行的标识值。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChatRunId {

    private String value;

    /**
     * 使用持久化主键创建字符串形式的 runId。
     */
    public static ChatRunId fromLong(Long id) {
        return id == null ? null : new ChatRunId(String.valueOf(id));
    }

    /**
     * 将当前 runId 转回 Long。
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
