package com.bolt.workbench.backend.modules.context.domain.snapshot;

import com.bolt.workbench.backend.modules.context.domain.WorkspaceFileType;
import java.util.Map;
import lombok.Builder;
import lombok.Value;

/**
 * 表达单个文件在 Context 准备中的选择、纳入与截断事实。
 */
@Value
@Builder
public class ContextSelectedFile {

    ContextSelectedFileId id;
    String path;
    String normalizedPath;
    WorkspaceFileType fileType;
    ContextSelectionSource selectionSource;
    Integer selectionRank;
    String reason;
    boolean selected;
    boolean included;
    boolean truncated;
    String truncationReason;
    Integer charCount;
    Integer estimatedTokens;
    String contentHash;
    @Builder.Default
    Map<String, Object> metadata = Map.of();

    /**
     * 标记被选择器选中但最终未进入 buffer 的文件，用于解释降级或过滤结果。
     */
    public boolean selectedButNotIncluded() {
        return selected && !included;
    }

    /**
     * 标记绕过 LLM selector 但被系统或用户上下文纳入的文件。
     */
    public boolean includedWithoutSelector() {
        return included && selectionSource != ContextSelectionSource.LLM_SELECTOR;
    }
}
