package com.bolt.workbench.backend.modules.context.domain;

/**
 * 统一解释旧前端的锁定元数据，但当前阶段不基于锁定状态做文件过滤决策。
 */
public class LockedFilePolicy {

    /**
     * 仅根据旧字段判断条目是否带锁，不参与 T03 的 available file 过滤。
     */
    public boolean isLocked(WorkspaceFile workspaceFile) {
        return Boolean.TRUE.equals(workspaceFile.getLocked()) || workspaceFile.getLockedByFolder() != null;
    }
}
