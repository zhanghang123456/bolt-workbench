package com.bolt.workbench.backend.modules.llm.domain;

import java.util.Optional;

/**
 * Prompt 模板仓储接口，屏蔽模板来源实现细节。
 */
public interface PromptTemplateRepository {

    Optional<PromptTemplate> findById(PromptTemplateId id);

    /**
     * 返回持久化存储中的模板主键，用于 resolution 继续查询 binding/version。
     * 内存仓储没有存储主键时返回 empty，避免向上泄漏 PO / Mapper。
     */
    default Optional<PromptTemplateId> findStorageIdByTemplateKey(PromptTemplateId id) {
        return Optional.empty();
    }

    /**
     * 缺少必需模板时立即失败，避免运行时退化为散落硬编码。
     */
    default PromptTemplate getRequired(PromptTemplateId id) {
        return findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Required prompt template not found: " + id.value()));
    }
}
