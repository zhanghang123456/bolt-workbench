package com.bolt.workbench.backend.modules.workspace.domain;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 封装 workspace 标识，兼容字符串上下文与持久化 Long 主键之间的转换。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class WorkspaceId {

    private String value;

    public static WorkspaceId fromLong(Long id) {
        return id == null ? null : new WorkspaceId(String.valueOf(id));
    }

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
