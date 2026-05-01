package com.bolt.workbench.backend.modules.context.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.Getter;

/**
 * 提供完整文件视图与可进入 context 的 available 文件视图，避免过滤规则在后续任务中重复实现。
 */
@Getter
public class WorkspaceFileIndex {

    private final WorkspaceFileMap workspaceFileMap;
    private final Map<String, WorkspaceFile> availableFilesByAbsolutePath;
    private final Map<String, WorkspaceFile> availableFilesByRelativePath;
    private final List<String> availableAbsolutePaths;
    private final List<String> availableRelativePaths;

    public WorkspaceFileIndex(
            WorkspaceFileMap workspaceFileMap,
            Map<String, WorkspaceFile> availableFilesByAbsolutePath,
            Map<String, WorkspaceFile> availableFilesByRelativePath) {
        this.workspaceFileMap = workspaceFileMap;
        this.availableFilesByAbsolutePath = Collections.unmodifiableMap(new LinkedHashMap<>(availableFilesByAbsolutePath));
        this.availableFilesByRelativePath = Collections.unmodifiableMap(new LinkedHashMap<>(availableFilesByRelativePath));
        this.availableAbsolutePaths = List.copyOf(this.availableFilesByAbsolutePath.keySet());
        this.availableRelativePaths = List.copyOf(this.availableFilesByRelativePath.keySet());
    }

    /**
     * 支持通过 absolute path 查找原始索引条目，满足 file selection 绝对路径场景。
     */
    public Optional<WorkspaceFile> findByAbsolutePath(String absolutePath) {
        return workspaceFileMap.findByAbsolutePath(absolutePath);
    }

    /**
     * 支持通过 relative path 查找原始索引条目，满足 annotation 和 context buffer 协议场景。
     */
    public Optional<WorkspaceFile> findByRelativePath(String relativePath) {
        return workspaceFileMap.findByRelativePath(relativePath);
    }

    public Optional<WorkspaceFile> findAvailableByAbsolutePath(String absolutePath) {
        return Optional.ofNullable(availableFilesByAbsolutePath.get(absolutePath));
    }

    public Optional<WorkspaceFile> findAvailableByRelativePath(String relativePath) {
        return Optional.ofNullable(availableFilesByRelativePath.get(relativePath));
    }
}
