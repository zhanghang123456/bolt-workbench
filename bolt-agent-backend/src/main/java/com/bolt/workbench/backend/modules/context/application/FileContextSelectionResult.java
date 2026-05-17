package com.bolt.workbench.backend.modules.context.application;

import com.bolt.workbench.backend.modules.context.domain.WorkspaceFile;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSelectionSource;
import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 表达文件选择阶段的输出，只返回选择结果、渲染缓冲区与 usage。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FileContextSelectionResult {

    private List<WorkspaceFile> selectedFiles;
    private List<String> selectedRelativePaths;
    private String renderedContextBuffer;
    private LlmUsage usage;
    private String promptTemplateId;
    private String promptTemplateVersion;
    @Builder.Default
    private ContextSelectionSource selectionSource = ContextSelectionSource.LLM_SELECTOR;
}
