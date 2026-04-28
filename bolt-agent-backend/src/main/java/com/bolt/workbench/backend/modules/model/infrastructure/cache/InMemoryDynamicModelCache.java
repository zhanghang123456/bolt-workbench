package com.bolt.workbench.backend.modules.model.infrastructure.cache;

import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Component
public class InMemoryDynamicModelCache implements DynamicModelCache {

    private final ConcurrentMap<DynamicModelCacheKey, CacheEntry> entries = new ConcurrentHashMap<>();

    @Override
    public Optional<List<ModelInfo>> get(DynamicModelCacheKey key) {
        CacheEntry entry = entries.get(key);
        if (entry == null) {
            return Optional.empty();
        }
        if (entry.expiresAt().isBefore(Instant.now())) {
            entries.remove(key);
            return Optional.empty();
        }
        return Optional.of(List.copyOf(entry.models()));
    }

    @Override
    public void put(DynamicModelCacheKey key, List<ModelInfo> models, Duration ttl) {
        entries.put(key, new CacheEntry(List.copyOf(models), Instant.now().plus(ttl)));
    }

    @Override
    public void evict(DynamicModelCacheKey key) {
        entries.remove(key);
    }

    @Override
    public void evictProvider(String providerName) {
        entries.keySet().removeIf(key -> providerName.equals(key.getProviderName()));
    }

    private record CacheEntry(List<ModelInfo> models, Instant expiresAt) {
    }
}
