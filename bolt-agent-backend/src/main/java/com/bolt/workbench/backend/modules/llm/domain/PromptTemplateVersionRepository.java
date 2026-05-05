package com.bolt.workbench.backend.modules.llm.domain;

import java.util.List;
import java.util.Optional;

/**
 * Prompt 模板版本仓储接口，只暴露业务语义查询与保存能力。
 */
public interface PromptTemplateVersionRepository {

    PromptTemplateVersion save(PromptTemplateVersion version);

    Optional<PromptTemplateVersion> findById(String id);

    List<PromptTemplateVersion> findByTemplateId(PromptTemplateId templateId);
}
