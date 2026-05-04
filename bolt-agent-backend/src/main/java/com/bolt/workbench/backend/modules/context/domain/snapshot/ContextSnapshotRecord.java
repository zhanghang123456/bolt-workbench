package com.bolt.workbench.backend.modules.context.domain.snapshot;

import java.time.OffsetDateTime;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * ContextSnapshot 领域持久化载体，保持与 application 语义一致。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ContextSnapshotRecord {

    private Long id;
    private Long runId;
    private Long conversationId;
    private String summaryText;
    private String contextBufferText;
    private Integer selectedFileCount;
    private Integer totalFileCount;
    private Integer ignoredFileCount;
    private Integer lockedFileCount;
    private Map<String, Object> usage;
    private Map<String, Object> snapshot;
    private OffsetDateTime createdAt;
}

