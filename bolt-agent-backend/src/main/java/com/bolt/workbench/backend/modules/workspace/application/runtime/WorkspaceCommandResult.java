package com.bolt.workbench.backend.modules.workspace.application.runtime;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 后端 workspace 命令执行结果，只返回续步和展示需要的安全摘要。
 */
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class WorkspaceCommandResult {

    private Long workspaceId;
    private String commandId;
    private String command;
    private Integer exitCode;
    private String stdoutTail;
    private String stderrTail;
    private Long durationMs;
    private Boolean revisionPersisted;
    private String revisionWarning;
}
