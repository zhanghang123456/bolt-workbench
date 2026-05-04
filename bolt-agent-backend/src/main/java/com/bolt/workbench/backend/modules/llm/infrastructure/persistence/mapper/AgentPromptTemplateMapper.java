package com.bolt.workbench.backend.modules.llm.infrastructure.persistence.mapper;

import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.entity.AgentPromptTemplatePo;
import com.mybatisflex.core.BaseMapper;

/**
 * Prompt 模板主表 Mapper，供后续模板仓储实现调用。
 */
public interface AgentPromptTemplateMapper extends BaseMapper<AgentPromptTemplatePo> {
}

