package com.bolt.workbench.backend.modules.chat.infrastructure.state;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.infrastructure.cache.RedisCacheConfig;
import com.bolt.workbench.backend.modules.chat.application.state.ChatRunStateGateway;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class ChatRunStateGatewayTest {

    /**
     * 同一 runId 在锁有效期内只能成功获取一次，释放后应允许再次获取。
     */
    @Test
    void shouldRejectDuplicateLockAndAllowReacquireAfterRelease() {
        InMemoryChatRunStateGateway gateway = new InMemoryChatRunStateGateway(redisCacheConfig());

        assertTrue(gateway.tryAcquireLock("1001"));
        assertFalse(gateway.tryAcquireLock("1001"));
        gateway.releaseLock("1001");
        assertTrue(gateway.tryAcquireLock("1001"));
    }

    /**
     * cancellation 标记写入后必须可读取，满足 run 级取消态基础查询能力。
     */
    @Test
    void shouldSetAndReadCancellationFlag() {
        InMemoryChatRunStateGateway gateway = new InMemoryChatRunStateGateway(redisCacheConfig());

        assertFalse(gateway.isCancelled("2001"));
        gateway.markCancelled("2001");
        assertTrue(gateway.isCancelled("2001"));
    }

    /**
     * 主存储故障时应回退到内存存储，避免 Redis 问题让普通 chat 主链路整体失败。
     */
    @Test
    void shouldFallbackWhenPrimaryGatewayFails() {
        ChatRunStateGateway primary = Mockito.mock(ChatRunStateGateway.class);
        InMemoryChatRunStateGateway fallback = new InMemoryChatRunStateGateway(redisCacheConfig());
        FailSafeChatRunStateGateway failSafe = new FailSafeChatRunStateGateway(primary, fallback);
        doThrow(new IllegalStateException("redis down")).when(primary).releaseLock("3001");
        when(primary.tryAcquireLock("3001")).thenThrow(new IllegalStateException("redis down"));
        when(primary.isCancelled("3001")).thenThrow(new IllegalStateException("redis down"));

        assertTrue(failSafe.tryAcquireLock("3001"));
        failSafe.releaseLock("3001");
        fallback.markCancelled("3001");
        assertTrue(failSafe.isCancelled("3001"));
    }

    private RedisCacheConfig redisCacheConfig() {
        RedisCacheConfig config = new RedisCacheConfig();
        config.setRunLockTtl(Duration.ofMinutes(15));
        config.setCancellationTtl(Duration.ofMinutes(30));
        return config;
    }
}
