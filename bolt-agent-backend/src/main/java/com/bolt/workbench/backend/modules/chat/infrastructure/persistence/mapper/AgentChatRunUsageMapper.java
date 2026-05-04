package com.bolt.workbench.backend.modules.chat.infrastructure.persistence.mapper;

import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.entity.AgentChatRunUsagePo;
import com.mybatisflex.core.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 使用量表 Mapper，负责 agent_chat_run_usage 的数据库访问。
 */
public interface AgentChatRunUsageMapper extends BaseMapper<AgentChatRunUsagePo> {

    @Select("SELECT * FROM agent_chat_run_usage WHERE run_id = #{runId} LIMIT 1")
    AgentChatRunUsagePo selectOneByRunId(@Param("runId") Long runId);
}

