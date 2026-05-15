package com.bolt.workbench.backend.infrastructure.cache;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 统一封装 Redis key 命名规则，确保后续缓存与运行态键都落在固定命名空间下。
 */
@Component
@RequiredArgsConstructor
public class CacheKeyPolicy {

    private final RedisCacheConfig redisCacheConfig;

    /**
     * 动态模型列表缓存沿用 provider + credential/baseUrl 哈希维度，profile/scope 已并入 credentialHash。
     */
    public String dynamicModelListKey(String provider, String credentialHash, String baseUrlHash) {
        return namespaced("model:list:%s:%s:%s".formatted(provider, credentialHash, baseUrlHash));
    }

    /**
     * 扩展 key 额外携带 profile/scope 指纹，便于排障时确认隔离维度但不泄露明文。
     */
    public String dynamicModelListKey(String provider, String credentialHash, String baseUrlHash, String profileScopeHash) {
        return namespaced("model:list:%s:%s:%s:%s".formatted(provider, profileScopeHash, credentialHash, baseUrlHash));
    }

    /**
     * ChatRun 运行锁预留固定 key 形态，方便后续接入分布式串行控制。
     */
    public String chatRunLockKey(String runId) {
        return namespaced("chat:run:%s:lock".formatted(runId));
    }

    /**
     * ChatRun 取消信号与锁分开存放，便于后续轮询取消态而不污染锁键。
     */
    public String chatRunCancellationKey(String runId) {
        return namespaced("chat:run:%s:cancelled".formatted(runId));
    }

    /**
     * 所有 key 统一补齐 `bolt:` 前缀，避免和其他应用或环境共享 Redis 时相互污染。
     */
    private String namespaced(String suffix) {
        String prefix = StringUtils.hasText(redisCacheConfig.getKeyPrefix()) ? redisCacheConfig.getKeyPrefix() : "bolt";
        return "%s:%s".formatted(prefix, suffix);
    }
}
