package com.bolt.workbench.backend.modules.chat.infrastructure.persistence.entity;

import com.bolt.workbench.backend.infrastructure.persistence.json.PostgresJsonbStringTypeHandler;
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
    @Id(keyType = KeyType.None)
    private Long id;
    @Column("conversation_id")
    private Long conversationId;
    @Column("request_message_id")
    private Long requestMessageId;
    @Column("assistant_message_id")
    private Long assistantMessageId;
    @Column("context_snapshot_id")
    private Long contextSnapshotId;
    private String provider;
    private String model;
    private String status;
    private String mode;
    @Column("created_at")
    private OffsetDateTime createdAt;
    @Column("started_at")
    private OffsetDateTime startedAt;
    @Column("context_prepared_at")
    private OffsetDateTime contextPreparedAt;
    @Column("first_token_at")
    private OffsetDateTime firstTokenAt;
    @Column("finished_at")
    private OffsetDateTime finishedAt;
    @Column("finish_reason")
    private String finishReason;
    @Column("error_code")
    private String errorCode;
    @Column("error_message")
    private String errorMessage;
    @Column("error_detail")
    private String errorDetail;
    @Column("trace_id")
    private String traceId;
    @Column(value = "request_metadata_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String requestMetadataJson;
    @Column(value = "runtime_options_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String runtimeOptionsJson;
    @Column(value = "extra_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String extraJson;
}

