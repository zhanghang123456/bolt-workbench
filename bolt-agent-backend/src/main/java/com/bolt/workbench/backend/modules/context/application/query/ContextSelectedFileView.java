package com.bolt.workbench.backend.modules.context.application.query;

import java.time.OffsetDateTime;
import java.util.Map;
import lombok.Builder;
import lombok.Value;

/**
 * 选中文件查询视图，仅返回排障所需元数据，避免暴露正文内容。
 */
@Value
@Builder
public class ContextSelectedFileView {
    Long id;
    String path;
    String normalizedPath;
    String fileType;
    String mimeType;
    String selectionSource;
    Integer selectionRank;
    String reason;
    Boolean selected;
    Boolean included;
    Boolean truncated;
    String truncationReason;
    Integer charCount;
    Integer tokenEstimate;
    String contentHash;
    Map<String, Object> metadata;
    OffsetDateTime createdAt;
}

