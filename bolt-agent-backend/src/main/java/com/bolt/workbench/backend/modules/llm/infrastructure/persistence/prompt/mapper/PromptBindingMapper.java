package com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.mapper;

import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.entity.PromptBindingPo;
import com.mybatisflex.core.BaseMapper;

/**
 * Prompt binding Mapper，仅提供基础持久化入口。
 */
public interface PromptBindingMapper extends BaseMapper<PromptBindingPo> {
}
