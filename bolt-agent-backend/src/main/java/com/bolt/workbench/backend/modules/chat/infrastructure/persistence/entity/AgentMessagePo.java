package com.bolt.workbench.backend.modules.chat.infrastructure.persistence.entity;

import com.mybatisflex.annotation.Column;
import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import java.time.OffsetDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 消息表持久化对象，对应 agent_message。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_message")
public class AgentMessagePo {
    @Id(keyType = KeyType.Auto)
    private Long id;
    @Column("conversation_id")
    private Long conversationId;
    @Column("run_id")
    private Long runId;
    private String role;
    @Column("content_text")
    private String contentText;
    @Column("content_json")
    private String contentJson;
    private String provider;
    private String model;
    @Column("sequence_no")
    private Long sequenceNo;
    @Column("created_at")
    private OffsetDateTime createdAt;
    @Column("metadata_json")
    private String metadataJson;
}

