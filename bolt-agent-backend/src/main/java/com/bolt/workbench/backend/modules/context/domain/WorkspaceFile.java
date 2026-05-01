package com.bolt.workbench.backend.modules.context.domain;

import lombok.Value;

/**
 * 承载单个 workspace 条目的归一化结果，同时保留旧前端锁定元数据供后续任务使用。
 */
@Value
public class WorkspaceFile {

    WorkspaceFilePath path;
    WorkspaceFileType type;
    String content;
    boolean binary;
    Boolean locked;
    String lockedByFolder;
}
