package com.bolt.workbench.backend.modules.chat.infrastructure.persistence.mapper;

import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.entity.AgentConversationPo;
import com.mybatisflex.core.BaseMapper;

/**
 * 会话表 Mapper，提供 agent_conversation 的基础 CRUD 入口。
 */
public interface AgentConversationMapper extends BaseMapper<AgentConversationPo> {
}

