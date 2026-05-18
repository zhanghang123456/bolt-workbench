package com.bolt.workbench.backend.modules.chat.domain.projectaction;

import lombok.Builder;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * canonical ProjectAction 领域对象：legacy artifact 规范化后的最小事实。
 * 与 stream DTO 解耦，避免 normalizer 直接耦合到 wire-format（见 T04 文档要求）。
 */
@Getter
@Builder
@RequiredArgsConstructor
public class ProjectAction {

    /** artifact 维度 id；优先沿用来源 id，否则由 normalizer 生成稳定值。 */
    private final String artifactId;

    /** action 维度 id；优先沿用 boltAction 的来源属性，否则按顺序生成。 */
    private final String actionId;

    /** 动作类型；不支持的类型不应进入此对象。 */
    private final ProjectActionType type;

    /** file action 的相对路径；shell/start 为 null。 */
    private final String filePath;

    /** file action 的写入语义；v1 仅允许 "write"，其他类型为 null。 */
    private final String operation;

    /** file action 的文本正文；shell/start 不使用此字段。 */
    private final String content;

    /** shell/start 命令；file 类型为 null。 */
    private final String command;

    /** 是否要求人工确认；shell 默认 true，start 由策略决定。 */
    private final boolean requiresApproval;
}
