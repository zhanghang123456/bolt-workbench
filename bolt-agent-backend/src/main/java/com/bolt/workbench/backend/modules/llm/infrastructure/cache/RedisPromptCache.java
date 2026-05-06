package com.bolt.workbench.backend.modules.llm.infrastructure.cache;

import com.bolt.workbench.backend.modules.llm.application.prompt.PromptResolutionResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Redis Prompt cache。任何 Redis 异常都只降级为空命中，保证旧接口可用。
 */
@Slf4j
@RequiredArgsConstructor
public class RedisPromptCache implements PromptCache {

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    @Override
    public Optional<PromptResolutionResult> get(String key) {
        try {
            String json = redisTemplate.opsForValue().get(key);
            if (json == null || json.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(objectMapper.readValue(json, PromptResolutionResult.class));
        } catch (Exception ex) {
            log.warn("Prompt Redis cache read failed, fallback to source: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public void put(String key, PromptResolutionResult result, Duration ttl) {
        try {
            redisTemplate.opsForValue().set(key, objectMapper.writeValueAsString(result), ttl);
        } catch (Exception ex) {
            log.warn("Prompt Redis cache write failed: {}", ex.getMessage());
        }
    }

    @Override
    public void evict(String key) {
        try {
            redisTemplate.delete(key);
        } catch (Exception ex) {
            log.warn("Prompt Redis cache eviction failed: {}", ex.getMessage());
        }
    }

    @Override
    public void evictTemplate(String templateKey) {
        // Resolution key 基于 hash，模板级批量清理由 T11 的 invalidator 统一处理。
    }
}
