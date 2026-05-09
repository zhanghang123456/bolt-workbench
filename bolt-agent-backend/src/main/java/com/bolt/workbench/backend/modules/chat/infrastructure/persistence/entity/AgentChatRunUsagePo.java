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
 * 运行 token 使用量持久化对象，对应 agent_chat_run_usage。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_chat_run_usage")
public class AgentChatRunUsagePo {
    @Id(keyType = KeyType.None)
    private Long id;
    @Column("run_id")
    private Long runId;
    @Column("input_tokens")
    private Integer inputTokens;
    @Column("output_tokens")
    private Integer outputTokens;
    @Column("total_tokens")
    private Integer totalTokens;
    @Column("reasoning_tokens")
    private Integer reasoningTokens;
    @Column("cached_tokens")
    private Integer cachedTokens;
    @Column(value = "raw_usage_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String rawUsageJson;
    @Column("created_at")
    private OffsetDateTime createdAt;
}

