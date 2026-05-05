package com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.mapper;

import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.entity.PromptTemplatePo;
import com.mybatisflex.core.BaseMapper;

/**
 * Prompt 模板身份 Mapper，仅提供基础持久化入口。
 */
public interface PromptTemplateMapper extends BaseMapper<PromptTemplatePo> {
}
