package com.bolt.workbench.backend.modules.context.infrastructure.persistence.entity;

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
 * 上下文快照持久化对象，对应 agent_context_snapshot。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_context_snapshot")
public class AgentContextSnapshotPo {
    @Id(keyType = KeyType.None)
    private Long id;
    @Column("run_id")
    private Long runId;
    @Column("conversation_id")
    private Long conversationId;
    @Column("request_message_id")
    private Long requestMessageId;
    @Column("assistant_message_id")
    private Long assistantMessageId;
    private String provider;
    private String model;
    @Column("chat_mode")
    private String chatMode;
    private String status;
    @Column("summary_text")
    private String summaryText;
    @Column("context_buffer_text")
    private String contextBufferText;
    @Column("context_buffer_stored")
    private Boolean contextBufferStored;
    @Column("context_buffer_hash")
    private String contextBufferHash;
    @Column("selected_file_count")
    private Integer selectedFileCount;
    @Column("total_file_count")
    private Integer totalFileCount;
    @Column("candidate_file_count")
    private Integer candidateFileCount;
    @Column("included_file_count")
    private Integer includedFileCount;
    @Column("ignored_file_count")
    private Integer ignoredFileCount;
    @Column("locked_file_count")
    private Integer lockedFileCount;
    @Column("summary_char_count")
    private Integer summaryCharCount;
    @Column("context_char_count")
    private Integer contextCharCount;
    @Column("estimated_input_tokens")
    private Integer estimatedInputTokens;
    @Column("messages_hash")
    private String messagesHash;
    @Column("workspace_index_hash")
    private String workspaceIndexHash;
    @Column("locked_files_hash")
    private String lockedFilesHash;
    @Column("ignored_paths_hash")
    private String ignoredPathsHash;
    @Column("model_selection_hash")
    private String modelSelectionHash;
    @Column("runtime_options_hash")
    private String runtimeOptionsHash;
    @Column("input_fingerprint")
    private String inputFingerprint;
    @Column("summary_prompt_template_id")
    private String summaryPromptTemplateId;
    @Column("summary_prompt_template_version")
    private String summaryPromptTemplateVersion;
    @Column("selector_prompt_template_id")
    private String selectorPromptTemplateId;
    @Column("selector_prompt_template_version")
    private String selectorPromptTemplateVersion;
    @Column("context_policy_version")
    private String contextPolicyVersion;
    @Column("summary_latency_ms")
    private Long summaryLatencyMs;
    @Column("file_index_latency_ms")
    private Long fileIndexLatencyMs;
    @Column("file_selection_latency_ms")
    private Long fileSelectionLatencyMs;
    @Column("render_latency_ms")
    private Long renderLatencyMs;
    @Column("total_latency_ms")
    private Long totalLatencyMs;
    @Column(value = "trace_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String traceJson;
    @Column(value = "usage_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String usageJson;
    @Column(value = "metadata_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String metadataJson;
    @Column("created_at")
    private OffsetDateTime createdAt;
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
