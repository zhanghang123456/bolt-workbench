package com.bolt.workbench.backend.modules.workspace.application.runtime;

/**
 * Workspace 内命令执行统一入口，供后续 ReAct/backend tool executor 复用。
 */
public interface WorkspaceCommandExecutor {

    WorkspaceCommandResult execute(WorkspaceCommandRequest request);

    void cancel(String commandId);
}
