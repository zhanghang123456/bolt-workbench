package com.bolt.workbench.backend.modules.chat.domain.run;

/**
 * ChatRun 生命周期状态，保持与数据库契约中的状态枚举一致。
 */
public enum ChatRunStatus {
    CREATED,
    CONTEXT_PREPARING,
    CONTEXT_PREPARED,
    STREAMING,
    COMPLETING,
    COMPLETED,
    FAILED,
    CANCELLING,
    CANCELLED,
    TIMEOUT;

    /**
     * D2: COMPLETED / FAILED / CANCELLED / TIMEOUT are terminal and irreversible.
     */
    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED || this == CANCELLED || this == TIMEOUT;
    }
}
