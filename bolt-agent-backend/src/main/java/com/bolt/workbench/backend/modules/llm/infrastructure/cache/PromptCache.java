package com.bolt.workbench.backend.modules.llm.infrastructure.cache;

import com.bolt.workbench.backend.modules.llm.application.prompt.PromptResolutionResult;
import java.time.Duration;
import java.util.Optional;

/**
 * Prompt resolution 缓存抽象。Redis 不可用时由实现保证 fail-safe。
 */
public interface PromptCache {

    Optional<PromptResolutionResult> get(String key);

    void put(String key, PromptResolutionResult result, Duration ttl);

    void evict(String key);

    void evictTemplate(String templateKey);
}
