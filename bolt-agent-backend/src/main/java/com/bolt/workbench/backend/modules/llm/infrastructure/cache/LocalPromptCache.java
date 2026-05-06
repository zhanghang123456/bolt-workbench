package com.bolt.workbench.backend.modules.llm.infrastructure.cache;

import com.bolt.workbench.backend.modules.llm.application.prompt.PromptResolutionResult;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * JVM 本地 Prompt resolution 缓存。
 */
public class LocalPromptCache implements PromptCache {

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();

    @Override
    public Optional<PromptResolutionResult> get(String key) {
        Entry entry = entries.get(key);
        if (entry == null) {
            return Optional.empty();
        }
        if (entry.expiresAt().isBefore(Instant.now())) {
            entries.remove(key);
            return Optional.empty();
        }
        return Optional.of(entry.result());
    }

    @Override
    public void put(String key, PromptResolutionResult result, Duration ttl) {
        if (key == null || result == null || ttl == null || ttl.isZero() || ttl.isNegative()) {
            return;
        }
        entries.put(key, new Entry(result, Instant.now().plus(ttl)));
    }

    @Override
    public void evict(String key) {
        entries.remove(key);
    }

    @Override
    public void evictTemplate(String templateKey) {
        entries.entrySet().removeIf(entry -> entry.getValue().result().template() != null
                && entry.getValue().result().template().getId() != null
                && templateKey.equals(entry.getValue().result().template().getId().value()));
    }

    private record Entry(PromptResolutionResult result, Instant expiresAt) {
    }
}
