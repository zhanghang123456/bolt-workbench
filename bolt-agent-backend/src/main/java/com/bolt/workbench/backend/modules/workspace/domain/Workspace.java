package com.bolt.workbench.backend.modules.workspace.domain;

import java.time.OffsetDateTime;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Workspace 元数据事实模型，只保存会话绑定、当前 revision 和安全摘要。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Workspace {

    private Long id;
    private Long conversationId;
    private Long currentRevisionNo;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    private Map<String, Object> metadata;
}
