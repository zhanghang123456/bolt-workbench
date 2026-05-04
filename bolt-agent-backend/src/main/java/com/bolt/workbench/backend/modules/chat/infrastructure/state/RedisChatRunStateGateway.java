package com.bolt.workbench.backend.modules.chat.infrastructure.state;

import com.bolt.workbench.backend.infrastructure.cache.CacheKeyPolicy;
import com.bolt.workbench.backend.infrastructure.cache.RedisCacheConfig;
import com.bolt.workbench.backend.modules.chat.application.state.ChatRunStateGateway;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Redis ChatRun 运行态实现：只写入轻量 lock/cancel 键，不保存请求内容。
 */
@RequiredArgsConstructor
public class RedisChatRunStateGateway implements ChatRunStateGateway {

    private static final String LOCK_VALUE = "1";
    private static final String CANCELLED_VALUE = "1";

    private final StringRedisTemplate redisTemplate;
    private final CacheKeyPolicy cacheKeyPolicy;
    private final RedisCacheConfig redisCacheConfig;

    @Override
    public boolean tryAcquireLock(String runId) {
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(
                cacheKeyPolicy.chatRunLockKey(runId),
                LOCK_VALUE,
                redisCacheConfig.getRunLockTtl());
        return Boolean.TRUE.equals(acquired);
    }

    @Override
    public void releaseLock(String runId) {
        redisTemplate.delete(cacheKeyPolicy.chatRunLockKey(runId));
    }

    @Override
    public void markCancelled(String runId) {
        redisTemplate.opsForValue().set(
                cacheKeyPolicy.chatRunCancellationKey(runId),
                CANCELLED_VALUE,
                redisCacheConfig.getCancellationTtl());
    }

    @Override
    public boolean isCancelled(String runId) {
        return Boolean.TRUE.equals(redisTemplate.hasKey(cacheKeyPolicy.chatRunCancellationKey(runId)));
    }
}
