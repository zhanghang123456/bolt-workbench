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
 * 运行主表持久化对象，对应 agent_chat_run。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_chat_run")
public class AgentChatRunPo {
    @Id(keyType = KeyType.Auto)
    private Long id;
    @Column("conversation_id")
    private Long conversationId;
    @Column("request_message_id")
    private Long requestMessageId;
    @Column("assistant_message_id")
    private Long assistantMessageId;
    private String provider;
    private String model;
    private String status;
    private String mode;
    @Column("started_at")
    private OffsetDateTime startedAt;
    @Column("finished_at")
    private OffsetDateTime finishedAt;
    @Column("finish_reason")
    private String finishReason;
    @Column("error_code")
    private String errorCode;
    @Column("error_message")
    private String errorMessage;
    @Column("trace_id")
    private String traceId;
    @Column("request_metadata_json")
    private String requestMetadataJson;
    @Column("runtime_options_json")
    private String runtimeOptionsJson;
    @Column("metadata_json")
    private String metadataJson;
}

