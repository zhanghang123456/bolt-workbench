package com.bolt.workbench.backend.modules.context.domain.snapshot;

import java.time.OffsetDateTime;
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
    private String path;
    private String fileType;
    private String reason;
    private Integer charCount;
    private Integer tokenEstimate;
    private String contentHash;
    private OffsetDateTime createdAt;
}

