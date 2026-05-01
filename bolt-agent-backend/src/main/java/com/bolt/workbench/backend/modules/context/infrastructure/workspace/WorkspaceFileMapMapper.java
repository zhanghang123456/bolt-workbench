package com.bolt.workbench.backend.modules.context.infrastructure.workspace;

import com.bolt.workbench.backend.modules.context.contract.dto.WorkspaceFileInputDto;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFile;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFileMap;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFilePath;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFileType;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 将旧前端 files map 统一映射为领域模型，后续索引与过滤都基于该中间层执行。
 */
@Component
public class WorkspaceFileMapMapper {

    private final WorkspacePathNormalizer pathNormalizer;

    public WorkspaceFileMapMapper(WorkspacePathNormalizer pathNormalizer) {
        this.pathNormalizer = pathNormalizer;
    }

    /**
     * 保留输入顺序与双路径索引，避免后续模块直接依赖原始 JSON 结构。
     */
    public WorkspaceFileMap map(Map<String, WorkspaceFileInputDto> files) {
        Map<String, WorkspaceFile> filesByAbsolutePath = new LinkedHashMap<>();
        Map<String, WorkspaceFile> filesByRelativePath = new LinkedHashMap<>();

        if (files == null || files.isEmpty()) {
            return new WorkspaceFileMap(filesByAbsolutePath, filesByRelativePath);
        }

        files.forEach((path, input) -> {
            WorkspaceFilePath workspaceFilePath = pathNormalizer.normalize(path);
            WorkspaceFile workspaceFile = new WorkspaceFile(
                    workspaceFilePath,
                    WorkspaceFileType.fromLegacyType(input == null ? null : input.getType()),
                    input == null ? null : input.getContent(),
                    input != null && Boolean.TRUE.equals(input.getIsBinary()),
                    input == null ? null : input.getIsLocked(),
                    input == null ? null : input.getLockedByFolder());
            filesByAbsolutePath.put(workspaceFilePath.getAbsolutePath(), workspaceFile);
            filesByRelativePath.put(workspaceFilePath.getRelativePath(), workspaceFile);
        });

        return new WorkspaceFileMap(filesByAbsolutePath, filesByRelativePath);
    }
}
