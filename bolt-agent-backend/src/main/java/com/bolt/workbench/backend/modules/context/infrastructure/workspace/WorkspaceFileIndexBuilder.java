package com.bolt.workbench.backend.modules.context.infrastructure.workspace;

import com.bolt.workbench.backend.modules.context.application.ContextProperties;
import com.bolt.workbench.backend.modules.context.contract.dto.WorkspaceFileInputDto;
import com.bolt.workbench.backend.modules.context.domain.IgnoredPathPolicy;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFile;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFileIndex;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFileMap;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFileType;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 基于统一路径和过滤规则构建 workspace 文件索引，供后续 summary 与 file selection 复用。
 */
@Component
public class WorkspaceFileIndexBuilder {

    private final ContextProperties contextProperties;
    private final WorkspaceFileMapMapper workspaceFileMapMapper;
    private final IgnoredPathPolicy ignoredPathPolicy = new IgnoredPathPolicy();

    public WorkspaceFileIndexBuilder(ContextProperties contextProperties, WorkspaceFileMapMapper workspaceFileMapMapper) {
        this.contextProperties = contextProperties;
        this.workspaceFileMapMapper = workspaceFileMapMapper;
    }

    /**
     * 直接接收旧前端 files map，避免调用方先理解领域模型再手动组装索引。
     */
    public WorkspaceFileIndex build(Map<String, WorkspaceFileInputDto> files) {
        return build(workspaceFileMapMapper.map(files));
    }

    /**
     * 输出完整索引与 available 文件视图，保证 absolute/relative 两种路径查询都可用。
     */
    public WorkspaceFileIndex build(WorkspaceFileMap workspaceFileMap) {
        Map<String, WorkspaceFile> availableByAbsolutePath = new LinkedHashMap<>();
        Map<String, WorkspaceFile> availableByRelativePath = new LinkedHashMap<>();

        for (WorkspaceFile workspaceFile : workspaceFileMap.allFiles()) {
            if (!isAvailableForContext(workspaceFile)) {
                continue;
            }
            availableByAbsolutePath.put(workspaceFile.getPath().getAbsolutePath(), workspaceFile);
            availableByRelativePath.put(workspaceFile.getPath().getRelativePath(), workspaceFile);
        }

        return new WorkspaceFileIndex(workspaceFileMap, availableByAbsolutePath, availableByRelativePath);
    }

    private boolean isAvailableForContext(WorkspaceFile workspaceFile) {
        if (workspaceFile.getType() != WorkspaceFileType.FILE) {
            return false;
        }
        if (workspaceFile.isBinary()) {
            return false;
        }
        if (workspaceFile.getContent() == null) {
            return false;
        }
        if (ignoredPathPolicy.isIgnored(workspaceFile.getPath().getRelativePath())) {
            return false;
        }
        return workspaceFile.getContent().length() <= contextProperties.getMaxFileSizeChars();
    }
}
