package com.bolt.workbench.backend.modules.chat.infrastructure.state;

import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSession;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSessionRegistry;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.stereotype.Component;

/**
 * 基于内存保存运行中的 AgentRunSession。
 */
@Component
public class InMemoryAgentRunSessionRegistry implements AgentRunSessionRegistry {

    private final ConcurrentMap<String, AgentRunSession> sessions = new ConcurrentHashMap<>();

    /**
     * 创建并注册 run session。
     */
    @Override
    public AgentRunSession create(String runId, int maxSteps) {
        AgentRunSession session = new AgentRunSession(runId, maxSteps);
        sessions.put(runId, session);
        return session;
    }

    /**
     * 查找指定 runId 对应的 session。
     */
    @Override
    public Optional<AgentRunSession> find(String runId) {
        return Optional.ofNullable(sessions.get(runId));
    }

    /**
     * 移除指定 runId 对应的 session。
     */
    @Override
    public void remove(String runId) {
        if (runId != null) {
            sessions.remove(runId);
        }
    }
}
