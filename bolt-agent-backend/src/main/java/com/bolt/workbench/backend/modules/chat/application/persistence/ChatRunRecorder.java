package com.bolt.workbench.backend.modules.chat.application.persistence;

import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;

/**
 * Chat 主链路持久化边界，收口 run 与 usage 的最小记录动作。
 */
public interface ChatRunRecorder {

    /**
     * 在模型调用前初始化 run 并标记 running，失败时允许中止请求。
     */
    void initializeOrThrow(ChatExecutionCommand command, ChatExecutionState executionState);

    /**
     * 成功完成后异步收敛 run/usage，失败仅记录日志不反向污染已发流事件。
     */
    void persistCompletionAsync(ChatExecutionCommand command, ChatExecutionState executionState);

    /**
     * started 后失败场景异步标记 run failed，并尽力补 usage。
     */
    void persistFailureAsync(ChatExecutionCommand command, ChatExecutionState executionState, Throwable error);
}
