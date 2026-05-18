package com.bolt.workbench.backend.modules.chat.application.tool;

import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptor;
import lombok.Value;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * T07 第二阶段：Chat 主链路 native tool calling 闸门选路结果。
 * nativeEnabled=true 时携带占位 tool descriptors，关闭时强制为空集合并由调用方回退 T05 legacy normalize。
 */
@Value
public class ChatNativeToolSelection {

    /** native tool calling 灰度是否开启；只有 flag + 能力同时满足时为 true。 */
    boolean nativeEnabled;

    /** 当前阶段冻结的 tool descriptors（仅占位，不绑定执行器），关闭时为空集合。 */
    List<ProjectActionToolDescriptor> toolDescriptors;

    /**
     * 复用单例的关闭选路结果，避免每次回退路径都新建对象。
     */
    private static final ChatNativeToolSelection DISABLED =
            new ChatNativeToolSelection(false, Collections.emptyList());

    /**
     * 关闭闸门并返回回退路径所需的稳定空结果。
     */
    public static ChatNativeToolSelection disabled() {
        return DISABLED;
    }

    /**
     * 开启闸门，注入当前阶段冻结的占位 tool descriptors，descriptors 为不可变副本。
     */
    public static ChatNativeToolSelection enabled(List<ProjectActionToolDescriptor> descriptors) {
        Objects.requireNonNull(descriptors, "descriptors must not be null when gate is enabled");
        return new ChatNativeToolSelection(true, List.copyOf(descriptors));
    }
}
