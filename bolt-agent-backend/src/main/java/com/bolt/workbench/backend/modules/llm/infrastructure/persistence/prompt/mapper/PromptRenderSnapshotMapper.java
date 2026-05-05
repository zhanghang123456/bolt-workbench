package com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.mapper;

import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.entity.PromptRenderSnapshotPo;
import com.mybatisflex.core.BaseMapper;

/**
 * Prompt 渲染快照 Mapper，仅提供基础持久化入口。
 */
public interface PromptRenderSnapshotMapper extends BaseMapper<PromptRenderSnapshotPo> {
}
