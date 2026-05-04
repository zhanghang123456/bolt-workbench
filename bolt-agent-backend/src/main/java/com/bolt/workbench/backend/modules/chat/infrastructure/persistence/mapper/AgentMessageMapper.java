package com.bolt.workbench.backend.modules.chat.infrastructure.persistence.mapper;

import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.entity.AgentMessagePo;
import com.mybatisflex.core.BaseMapper;

/**
 * 消息表 Mapper，供后续 Repository 封装调用。
 */
public interface AgentMessageMapper extends BaseMapper<AgentMessagePo> {
}

