package com.bolt.workbench.backend.modules.llm.domain;

import java.util.List;
import java.util.Optional;

/**
 * Prompt 模板仓储接口，屏蔽模板来源实现细节。
 */
public interface PromptTemplateRepository {

    Optional<PromptTemplate> findById(PromptTemplateId id);

    /**
     * 返回全部模板身份，供管理 API 查询。内存实现可返回内置模板。
     */
    default List<PromptTemplate> findAll() {
        return List.of();
    }

    /**
     * 保存模板身份，默认实现拒绝写入，避免误把内存 fallback 当成可写存储。
     */
    default PromptTemplate save(PromptTemplate template) {
        throw new UnsupportedOperationException("Prompt template repository is read-only");
    }

    /**
     * 返回持久化存储中的模板主键，用于 resolution 继续查询 binding/version。
     * 内存仓储没有存储主键时返回 empty，避免向上泄漏 PO / Mapper。
     */
    default Optional<PromptTemplateId> findStorageIdByTemplateKey(PromptTemplateId id) {
        return Optional.empty();
    }

    /**
     * 通过持久化主键反查模板业务 key，供管理发布与缓存失效使用。
     */
    default Optional<PromptTemplateId> findTemplateKeyByStorageId(PromptTemplateId storageId) {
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
