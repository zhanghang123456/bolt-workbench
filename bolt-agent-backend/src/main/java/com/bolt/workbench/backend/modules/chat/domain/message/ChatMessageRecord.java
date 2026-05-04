package com.bolt.workbench.backend.modules.chat.domain.message;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Message 持久化事实模型，保存本次请求 user message 与 assistant 完整输出。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatMessageRecord {

    private Long id;
    private Long conversationId;
    private String role;
    private String contentText;
    private List<Map<String, Object>> contentJson;
    private String provider;
    private String model;
    private Long runId;
    private Long sequenceNo;
    private OffsetDateTime createdAt;
    private Map<String, Object> metadata;
}
