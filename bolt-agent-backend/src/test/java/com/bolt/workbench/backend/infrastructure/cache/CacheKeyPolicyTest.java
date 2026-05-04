package com.bolt.workbench.backend.infrastructure.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class CacheKeyPolicyTest {

    /**
     * cancellation key 必须与契约保持一致，后缀固定为 :cancelled。
     */
    @Test
    void shouldUseCancelledSuffixForChatRunCancellationKey() {
        RedisCacheConfig config = new RedisCacheConfig();
        config.setKeyPrefix("bolt");
        CacheKeyPolicy keyPolicy = new CacheKeyPolicy(config);

        assertEquals("bolt:chat:run:42:cancelled", keyPolicy.chatRunCancellationKey("42"));
    }
}
