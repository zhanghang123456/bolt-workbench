package com.bolt.workbench.backend.modules.context.infrastructure.render;

import com.bolt.workbench.backend.modules.context.domain.WorkspaceFile;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFileType;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 使用旧 boltArtifact 协议渲染代码上下文，确保 filePath 始终输出 relative path。
 */
@Component
public class BoltArtifactContextRenderer implements ContextBufferRenderer {

    /**
     * 仅渲染可读文件项，不把 folder 或空内容条目带入最终 context buffer。
     */
    @Override
    public String render(List<WorkspaceFile> files) {
        List<WorkspaceFile> safeFiles = files == null ? List.of() : files;
        String renderedFiles = safeFiles.stream()
                .filter(this::renderable)
                .map(this::renderFile)
                .reduce((left, right) -> left + "\n" + right)
                .orElse("");
        return "<boltArtifact id=\"code-content\" title=\"Code Content\" >\n"
                + renderedFiles
                + "\n</boltArtifact>";
    }

    /**
     * 保持旧 `<boltAction type="file" filePath="...">` 结构，正文直接使用文件内容。
     */
    private String renderFile(WorkspaceFile workspaceFile) {
        return "<boltAction type=\"file\" filePath=\""
                + workspaceFile.getPath().getRelativePath()
                + "\">"
                + workspaceFile.getContent()
                + "</boltAction>";
    }

    private boolean renderable(WorkspaceFile workspaceFile) {
        return workspaceFile != null
                && workspaceFile.getType() == WorkspaceFileType.FILE
                && !workspaceFile.isBinary()
                && workspaceFile.getContent() != null;
    }
}
