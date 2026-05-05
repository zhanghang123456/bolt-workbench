package com.bolt.workbench.backend.modules.llm.domain;

import java.util.List;
import java.util.Optional;

/**
 * Prompt 场景绑定仓储接口，保留业务语义并隐藏持久化细节。
 */
public interface PromptBindingRepository {

    PromptBinding save(PromptBinding binding);

    Optional<PromptBinding> findById(String id);

    List<PromptBinding> findByTemplateId(PromptTemplateId templateId);
}
