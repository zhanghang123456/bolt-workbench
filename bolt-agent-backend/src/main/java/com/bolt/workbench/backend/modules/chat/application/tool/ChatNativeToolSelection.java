package com.bolt.workbench.backend.modules.chat.application.tool;

import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptor;
import lombok.Value;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Chat 主链路 native ProjectAction mode 选择结果。
 * enabled 时携带 tool descriptors 与诊断摘要，disabled 时不代表可回退文本协议。
 */
@Value
public class ChatNativeToolSelection {

    /** native tool calling 是否开启；只由 resolver 根据 build/native flag/descriptor/override 决定。 */
    boolean nativeEnabled;

    /** 当前阶段冻结的 tool descriptors，不绑定执行器，关闭时为空集合。 */
    List<ProjectActionToolDescriptor> toolDescriptors;

    /** 选路原因码，用于日志、metadata 和排障。 */
    String reasonCode;

    /** strict schema 是否可下发；UNKNOWN/UNSUPPORTED 时为 false 但 validator 仍保留。 */
    boolean strictMode;

    /** 模型能力诊断摘要，不参与安全决策。 */
    Map<String, String> capabilitySummary;

    /** 当前工具集合的稳定 schema hash，便于跨 prompt/provider 排障。 */
    String toolSchemaHash;

    /**
     * 复用单例的关闭选路结果，避免每次回退路径都新建对象。
     */
    private static final ChatNativeToolSelection DISABLED =
            new ChatNativeToolSelection(
                    false,
                    Collections.emptyList(),
                    "disabled",
                    false,
                    Collections.emptyMap(),
                    null);

    /**
     * 关闭 native mode 并返回稳定空结果。
     */
    public static ChatNativeToolSelection disabled() {
        return DISABLED;
    }

    /**
     * 按指定原因关闭 native mode，保留诊断原因但不携带 descriptors。
     */
    public static ChatNativeToolSelection disabled(String reasonCode, Map<String, String> capabilitySummary) {
        return new ChatNativeToolSelection(
                false,
                Collections.emptyList(),
                reasonCode,
                false,
                safeSummary(capabilitySummary),
                null);
    }

    /**
     * 开启 native mode，注入当前阶段冻结的 tool descriptors 与 strict/schema 摘要。
     */
    public static ChatNativeToolSelection enabled(List<ProjectActionToolDescriptor> descriptors) {
        return enabled(descriptors, false, Collections.emptyMap(), null);
    }

    /**
     * 开启 native mode 的完整工厂方法，统一复制集合避免调用方后续修改。
     */
    public static ChatNativeToolSelection enabled(
            List<ProjectActionToolDescriptor> descriptors,
            boolean strictMode,
            Map<String, String> capabilitySummary,
            String toolSchemaHash) {
        Objects.requireNonNull(descriptors, "descriptors must not be null when gate is enabled");
        return new ChatNativeToolSelection(
                true,
                List.copyOf(descriptors),
                "native_tools",
                strictMode,
                safeSummary(capabilitySummary),
                toolSchemaHash);
    }

    /**
     * 复制诊断摘要，确保返回对象不可被外部修改。
     */
    private static Map<String, String> safeSummary(Map<String, String> capabilitySummary) {
        if (capabilitySummary == null || capabilitySummary.isEmpty()) {
            return Collections.emptyMap();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(capabilitySummary));
    }
}
