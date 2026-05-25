package com.bolt.workbench.backend.modules.llm.domain;

import java.util.List;

import dev.langchain4j.agent.tool.ToolSpecification;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * LLM 执行选项的统一载体：聚合流式开关、采样参数与 native tool calling 相关的工具规格列表。
 * 字段语义保持向后兼容，新增字段缺省 null 以便 legacy 路径不感知。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LlmExecutionOptions {

    private Double temperature;
    private Integer maxTokens;
    private Integer maxCompletionTokens;
    private Boolean toolChoiceNone;
    private Boolean reasoningModel;
    private Boolean streamOutput;

    /**
     * 第三阶段子阶段 B 起：当 native tool calling 启用时，承载下发给 LLM 的工具规格列表。
     * 缺省 null 保持与 legacy normalize 路径完全等价。
     */
    private List<ToolSpecification> toolSpecifications;

    /**
     * native tool calling 灰度模式三态开关：null / false 走 legacy normalize；true 走 native 工具路径。
     */
    private Boolean nativeToolMode;

    /** native tool 集合的聚合 schema hash，仅用于安全观测 metadata。 */
    private String nativeToolSchemaHash;

    /** strict 下发状态摘要，避免 provider invocation metadata 误宣称 strict 已启用。 */
    private String nativeToolStrictStatus;

    /**
     * 统一提供流式开关判定，减少应用层重复空值判断。
     */
    public boolean streamOutputEnabled() {
        return Boolean.TRUE.equals(streamOutput);
    }

    /**
     * native tool calling 模式判定收口：仅当显式置 true 时启用，避免与 legacy 路径混淆。
     */
    public boolean nativeToolModeEnabled() {
        return Boolean.TRUE.equals(nativeToolMode);
    }
}
