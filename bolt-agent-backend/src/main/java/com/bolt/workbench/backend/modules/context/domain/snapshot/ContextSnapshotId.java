package com.bolt.workbench.backend.modules.context.domain.snapshot;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Value;

/**
 * ContextSnapshot 聚合根标识，隔离数据库 Long 主键与领域语义。
 */
@Value
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ContextSnapshotId {

    Long value;

    /**
     * 创建快照标识并校验正整数约束，避免无效主键进入领域层。
     */
    public static ContextSnapshotId of(Long value) {
        if (value == null || value <= 0) {
            throw new IllegalArgumentException("context snapshot id must be positive");
        }
        return new ContextSnapshotId(value);
    }

    /**
     * 将领域标识转换为字符串，便于 annotation metadata 或日志后续引用。
     */
    public String asString() {
        return String.valueOf(value);
    }
}
