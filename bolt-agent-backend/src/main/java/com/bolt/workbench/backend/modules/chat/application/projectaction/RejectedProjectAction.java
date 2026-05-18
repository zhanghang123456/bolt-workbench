package com.bolt.workbench.backend.modules.chat.application.projectaction;

import lombok.Builder;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 被 normalizer 拒绝的 action 记录。仅保留足够追踪的最小信息，
 * 不携带 content/command 原文以避免凭证泄露。
 */
@Getter
@Builder
@RequiredArgsConstructor
public class RejectedProjectAction {

    /** 所属 artifact id（normalizer 补齐后的值）。 */
    private final String artifactId;

    /** action 顺序号或 attributes 内的原始 id，用于定位问题。 */
    private final String actionRef;

    /** 原始 type 属性字符串，null 表示未提供。 */
    private final String rawType;

    /** 拒绝码，与 ProjectActionValidator 中的常量一致。 */
    private final String code;

    /** 供日志/UI 展示的描述，禁止包含原始凭证。 */
    private final String message;
}
