package com.bolt.workbench.backend.modules.workspace.domain;

import java.time.OffsetDateTime;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Workspace revision 摘要，只记录版本号和安全元数据，不存完整文件内容。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkspaceRevision {

    private Long id;
    private Long workspaceId;
    private Long revisionNo;
    private Map<String, Object> summary;
    private OffsetDateTime createdAt;
}
