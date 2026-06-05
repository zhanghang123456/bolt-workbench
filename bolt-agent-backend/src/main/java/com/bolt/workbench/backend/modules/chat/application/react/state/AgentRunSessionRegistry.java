package com.bolt.workbench.backend.modules.chat.application.react.state;

import java.util.Optional;

/**
 * 抽象 ReAct 运行会话仓库，避免 observation 接口直接依赖具体内存实现。
 */
public interface AgentRunSessionRegistry {

    /**
     * 在 `/api/chat` 首次进入 ReAct 主循环时注册会话。
     */
    AgentRunSession create(String runId, int maxSteps);

    /**
     * observation 回传与取消路径通过 runId 查找当前会话。
     */
    Optional<AgentRunSession> find(String runId);

    /**
     * run 进入终态后释放会话，避免旧 observation 继续命中已结束运行。
     */
    void remove(String runId);
}
