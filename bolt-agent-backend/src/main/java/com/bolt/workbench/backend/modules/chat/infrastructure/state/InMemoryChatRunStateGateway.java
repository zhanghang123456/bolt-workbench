package com.bolt.workbench.backend.modules.chat.infrastructure.state;

import com.bolt.workbench.backend.infrastructure.cache.RedisCacheConfig;
import com.bolt.workbench.backend.modules.chat.application.state.ChatRunStateGateway;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import lombok.RequiredArgsConstructor;

/**
 * 内存态 ChatRun 状态实现：用于 Redis 不可用或显式 memory 模式下的本地降级。
 */
@RequiredArgsConstructor
public class InMemoryChatRunStateGateway implements ChatRunStateGateway {

    private final RedisCacheConfig redisCacheConfig;
    private final ConcurrentMap<String, Instant> lockEntries = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, Instant> cancellationEntries = new ConcurrentHashMap<>();

    @Override
    public boolean tryAcquireLock(String runId) {
        Instant now = Instant.now();
        Instant nextExpiry = now.plus(redisCacheConfig.getRunLockTtl());
        return lockEntries.compute(runId, (ignored, expiresAt) -> {
            if (expiresAt == null || !expiresAt.isAfter(now)) {
                return nextExpiry;
            }
            return expiresAt;
        }) == nextExpiry;
    }

    @Override
    public void releaseLock(String runId) {
        lockEntries.remove(runId);
    }

    @Override
    public void markCancelled(String runId) {
        cancellationEntries.put(runId, Instant.now().plus(redisCacheConfig.getCancellationTtl()));
    }

    @Override
    public boolean isCancelled(String runId) {
        Instant expiresAt = cancellationEntries.get(runId);
        if (expiresAt == null) {
            return false;
        }
        if (!expiresAt.isAfter(Instant.now())) {
            cancellationEntries.remove(runId, expiresAt);
            return false;
        }
        return true;
    }
}
