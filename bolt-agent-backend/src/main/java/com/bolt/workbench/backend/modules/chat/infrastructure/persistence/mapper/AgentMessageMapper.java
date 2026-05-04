package com.bolt.workbench.backend.modules.chat.infrastructure.persistence.mapper;

import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.entity.AgentMessagePo;
import com.mybatisflex.core.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 消息表 Mapper，供后续 Repository 封装调用。
 */
public interface AgentMessageMapper extends BaseMapper<AgentMessagePo> {

    @Select("""
            SELECT id, conversation_id AS conversationId, run_id AS runId, role,
                   content_text AS contentText, content_json AS contentJson,
                   provider, model, sequence_no AS sequenceNo,
                   created_at AS createdAt, metadata_json AS metadataJson
            FROM agent_message
            WHERE conversation_id = #{conversationId}
            ORDER BY sequence_no ASC
            """)
    List<AgentMessagePo> selectByConversationId(@Param("conversationId") Long conversationId);

    @Select("""
            SELECT id, conversation_id AS conversationId, run_id AS runId, role,
                   content_text AS contentText, content_json AS contentJson,
                   provider, model, sequence_no AS sequenceNo,
                   created_at AS createdAt, metadata_json AS metadataJson
            FROM agent_message
            WHERE conversation_id = #{conversationId}
            ORDER BY sequence_no DESC
            LIMIT #{limit}
            """)
    List<AgentMessagePo> selectRecentByConversationId(@Param("conversationId") Long conversationId, @Param("limit") int limit);

    @Select("SELECT COALESCE(MAX(sequence_no), 0) FROM agent_message WHERE conversation_id = #{conversationId}")
    Long selectMaxSequenceNo(@Param("conversationId") Long conversationId);
}

