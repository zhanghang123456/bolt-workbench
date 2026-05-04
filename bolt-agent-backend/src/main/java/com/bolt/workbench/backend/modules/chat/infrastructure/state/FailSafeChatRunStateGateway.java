package com.bolt.workbench.backend.modules.chat.infrastructure.state;

import com.bolt.workbench.backend.modules.chat.application.state.ChatRunStateGateway;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Redis 主实现失败时降级内存实现，满足 run lock/cancellation 的故障隔离需求。
 */
@Slf4j
@RequiredArgsConstructor
public class FailSafeChatRunStateGateway implements ChatRunStateGateway {

    private final ChatRunStateGateway delegate;
    private final ChatRunStateGateway fallback;

    @Override
    public boolean tryAcquireLock(String runId) {
        try {
            return delegate.tryAcquireLock(runId);
        } catch (Exception exception) {
            log.warn("ChatRun lock acquisition failed on primary state store, fallback to memory: {}", exception.getMessage());
            return fallback.tryAcquireLock(runId);
        }
    }

    @Override
    public void releaseLock(String runId) {
        try {
            delegate.releaseLock(runId);
            fallback.releaseLock(runId);
        } catch (Exception exception) {
            log.warn("ChatRun lock release failed on primary state store, fallback to memory: {}", exception.getMessage());
            fallback.releaseLock(runId);
        }
    }

    @Override
    public void markCancelled(String runId) {
        try {
            delegate.markCancelled(runId);
            fallback.markCancelled(runId);
        } catch (Exception exception) {
            log.warn("ChatRun cancellation write failed on primary state store, fallback to memory: {}", exception.getMessage());
            fallback.markCancelled(runId);
        }
    }

    @Override
    public boolean isCancelled(String runId) {
        try {
            return delegate.isCancelled(runId) || fallback.isCancelled(runId);
        } catch (Exception exception) {
            log.warn("ChatRun cancellation read failed on primary state store, fallback to memory: {}", exception.getMessage());
            return fallback.isCancelled(runId);
        }
    }
}
