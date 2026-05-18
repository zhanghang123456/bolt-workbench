package com.bolt.workbench.backend.modules.chat.domain.projectaction;

/**
 * ProjectAction v1 仅枚举 file/shell/start 三类动作。
 * supabase、deploy 等暂未纳入契约，遇到时由解析层拒绝而不是新增成员。
 */
public enum ProjectActionType {
    FILE,
    SHELL,
    START
}
