package com.bolt.workbench.backend.modules.chat.application.tool;

import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptor;
import lombok.Value;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 描述一次 Chat 执行的 native tool mode 选路结果。
 */
@Value
public class ChatNativeToolSelection {

    /** 是否开启 native tool calling。 */
    boolean nativeEnabled;

    /** 当前选路携带的工具描述集合。 */
    List<ProjectActionToolDescriptor> toolDescriptors;

    /** 选路原因码。 */
    String reasonCode;

    /** 是否使用 strict schema。 */
    boolean strictMode;

    /** 模型能力摘要。 */
    Map<String, String> capabilitySummary;

    /** 当前工具集合的 schema 摘要。 */
    String toolSchemaHash;

    /** 复用固定的关闭结果。 */
    private static final ChatNativeToolSelection DISABLED =
            new ChatNativeToolSelection(
                    false,
                    Collections.emptyList(),
                    "disabled",
                    false,
                    Collections.emptyMap(),
                    null);

    /**
     * 返回关闭状态的空选路结果。
     */
    public static ChatNativeToolSelection disabled() {
        return DISABLED;
    }

    /**
     * 按指定原因关闭 native mode。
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
     * 使用默认参数开启 native mode。
     */
    public static ChatNativeToolSelection enabled(List<ProjectActionToolDescriptor> descriptors) {
        return enabled(descriptors, false, Collections.emptyMap(), null);
    }

    /**
     * 开启 native mode 并复制传入的工具描述和摘要。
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
     * 复制诊断摘要并返回只读结果。
     */
    private static Map<String, String> safeSummary(Map<String, String> capabilitySummary) {
        if (capabilitySummary == null || capabilitySummary.isEmpty()) {
            return Collections.emptyMap();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(capabilitySummary));
    }
}
