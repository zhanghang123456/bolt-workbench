package com.bolt.workbench.backend.modules.llm.infrastructure.cache;

import com.bolt.workbench.backend.modules.llm.application.prompt.PromptCacheInvalidator;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Prompt cache 失效器。当前复用 PromptCache 的模板级失效能力；Redis 异常由 cache 实现 fail-safe。
 */
@Slf4j
@RequiredArgsConstructor
public class RedisPromptCacheInvalidator implements PromptCacheInvalidator {

    private final PromptCache promptCache;

    @Override
    public void invalidateTemplate(PromptTemplateId templateId) {
        if (templateId == null || templateId.value() == null || templateId.value().isBlank()) {
            return;
        }
        try {
            promptCache.evictTemplate(templateId.value());
        } catch (RuntimeException ex) {
            log.warn("Prompt cache invalidation failed for templateKey={}: {}", templateId.value(), ex.getMessage());
        }
    }
}
