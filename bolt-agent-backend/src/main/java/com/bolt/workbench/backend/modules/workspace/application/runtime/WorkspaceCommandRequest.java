package com.bolt.workbench.backend.modules.workspace.application.runtime;

import java.time.Duration;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 后端 workspace 命令执行请求，只携带执行所需的安全输入。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkspaceCommandRequest {

    private Long workspaceId;
    private String commandId;
    private String command;
    private Duration timeout;
    private String networkPolicy;
}
