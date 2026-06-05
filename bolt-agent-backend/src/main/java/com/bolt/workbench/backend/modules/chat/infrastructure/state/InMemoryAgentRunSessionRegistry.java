package com.bolt.workbench.backend.modules.chat.infrastructure.state;

import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSession;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSessionRegistry;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.stereotype.Component;

/**
 * 第一版先以进程内会话承接 ReAct observation 闭环，为后续持久化扩展保留接口边界。
 */
@Component
public class InMemoryAgentRunSessionRegistry implements AgentRunSessionRegistry {

    private final ConcurrentMap<String, AgentRunSession> sessions = new ConcurrentHashMap<>();

    /**
     * 注册 run session 时直接覆盖旧值，保证同 runId 重试不会残留过期等待器。
     */
    @Override
    public AgentRunSession create(String runId, int maxSteps) {
        AgentRunSession session = new AgentRunSession(runId, maxSteps);
        sessions.put(runId, session);
        return session;
    }

    /**
     * 查找当前 run session 时只返回 Optional，避免 controller 自己判空拼异常。
     */
    @Override
    public Optional<AgentRunSession> find(String runId) {
        return Optional.ofNullable(sessions.get(runId));
    }

    /**
     * run 终态后移除会话，避免 observation 再次推进已结束流。
     */
    @Override
    public void remove(String runId) {
        if (runId != null) {
            sessions.remove(runId);
        }
    }
}
