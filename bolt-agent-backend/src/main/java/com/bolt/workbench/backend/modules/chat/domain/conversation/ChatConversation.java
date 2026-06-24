package com.bolt.workbench.backend.modules.chat.domain.conversation;

import java.time.OffsetDateTime;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Conversation 事实模型，是 Message 与 ChatRun 的服务端对话容器。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatConversation {

    private Long id;
    private String userId;
    private String tenantId;
    private String title;
    private String status;
    private String source;
    private Long workspaceId;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    private OffsetDateTime archivedAt;
    private OffsetDateTime deletedAt;
    private Map<String, Object> metadata;
}
