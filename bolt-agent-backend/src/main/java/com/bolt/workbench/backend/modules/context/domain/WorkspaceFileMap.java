package com.bolt.workbench.backend.modules.context.domain;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import lombok.Getter;

/**
 * 保存输入 files map 的双路径索引，供后续阶段在不过滤的前提下访问原始文件视图。
 */
@Getter
public class WorkspaceFileMap {

    private final Map<String, WorkspaceFile> filesByAbsolutePath;
    private final Map<String, WorkspaceFile> filesByRelativePath;

    public WorkspaceFileMap(Map<String, WorkspaceFile> filesByAbsolutePath, Map<String, WorkspaceFile> filesByRelativePath) {
        this.filesByAbsolutePath = Collections.unmodifiableMap(new LinkedHashMap<>(filesByAbsolutePath));
        this.filesByRelativePath = Collections.unmodifiableMap(new LinkedHashMap<>(filesByRelativePath));
    }

    /**
     * 基于 absolute path 读取映射后的文件模型，供路径归一化后的主链路复用。
     */
    public Optional<WorkspaceFile> findByAbsolutePath(String absolutePath) {
        return Optional.ofNullable(filesByAbsolutePath.get(absolutePath));
    }

    /**
     * 基于 relative path 读取映射后的文件模型，供 annotation 和 buffer 协议直接使用。
     */
    public Optional<WorkspaceFile> findByRelativePath(String relativePath) {
        return Optional.ofNullable(filesByRelativePath.get(relativePath));
    }

    public Collection<WorkspaceFile> allFiles() {
        return filesByAbsolutePath.values();
    }
}
