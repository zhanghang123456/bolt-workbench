package com.bolt.workbench.backend.modules.context.domain.snapshot;

import java.time.OffsetDateTime;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * SelectedFile 领域载体，按最小字段保存上下文文件选择结果。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ContextSelectedFileRecord {

    private Long id;
    private Long snapshotId;
    private Long runId;
    private Long conversationId;
    private String path;
    private String normalizedPath;
    private String fileType;
    private String mimeType;
    private String selectionSource;
    private Integer selectionRank;
    private String reason;
    private Boolean selected;
    private Boolean included;
    private Boolean truncated;
    private String truncationReason;
    private Integer charCount;
    private Integer tokenEstimate;
    private String contentHash;
    @Builder.Default
    private Map<String, Object> metadata = Map.of();
    private OffsetDateTime createdAt;
}
