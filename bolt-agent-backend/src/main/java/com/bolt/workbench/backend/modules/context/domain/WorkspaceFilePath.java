package com.bolt.workbench.backend.modules.context.domain;

import lombok.Value;

/**
 * 同时保留 absolute 与 relative 视图，避免后续任务在不同协议间反复做字符串转换。
 */
@Value
public class WorkspaceFilePath {

    String absolutePath;
    String relativePath;
}
