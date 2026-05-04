package com.bolt.workbench.backend.modules.chat.domain.run;

/**
 * ChatRun 生命周期状态，保持与数据库契约中的状态枚举一致。
 */
public enum ChatRunStatus {
    CREATED,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED,
    TIMEOUT
}
