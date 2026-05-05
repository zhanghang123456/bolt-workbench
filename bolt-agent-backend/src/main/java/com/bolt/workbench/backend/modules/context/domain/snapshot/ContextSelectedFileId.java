package com.bolt.workbench.backend.modules.context.domain.snapshot;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Value;

/**
 * ContextSelectedFile 标识，保持文件选择事实与持久化主键解耦。
 */
@Value
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ContextSelectedFileId {

    Long value;

    /**
     * 创建文件选择标识并拒绝空值或非正数。
     */
    public static ContextSelectedFileId of(Long value) {
        if (value == null || value <= 0) {
            throw new IllegalArgumentException("context selected file id must be positive");
        }
        return new ContextSelectedFileId(value);
    }

    /**
     * 提供字符串形式给后续 trace 或 metadata 使用。
     */
    public String asString() {
        return String.valueOf(value);
    }
}
