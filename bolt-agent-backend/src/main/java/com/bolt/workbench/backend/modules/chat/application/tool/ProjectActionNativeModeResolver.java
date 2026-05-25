package com.bolt.workbench.backend.modules.chat.application.tool;

import com.bolt.workbench.backend.common.flag.FeatureFlagService;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionValidator;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptor;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptors;
import com.bolt.workbench.backend.modules.chat.domain.mode.ChatMode;
import com.bolt.workbench.backend.modules.chat.domain.projectaction.ProjectActionValidationResult;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * ProjectAction native mode 的唯一选路入口。
 * 能力字段只作为 strict/streaming/诊断输入，UNKNOWN 不阻断 build native 主路径。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProjectActionNativeModeResolver {

    /** ProjectAction 与 native-tools 双 flag 由统一 FeatureFlagService 提供，避免业务层直接读取配置。 */
    private final FeatureFlagService featureFlagService;

    /** descriptor 出闸前仍通过 validator 校验，schema strict 不是唯一安全边界。 */
    private final ProjectActionValidator projectActionValidator;

    /**
     * 默认解析入口：无显式 provider/model disable override 时，只按契约选择 native 或 disabled。
     */
    public ChatNativeToolSelection resolve(String chatMode, ModelCapabilityProfile capabilityProfile) {
        return resolve(chatMode, capabilityProfile, false);
    }

    /**
     * 按契约解析 native mode；只有显式 disable override 才因模型侧配置关闭 native。
     */
    public ChatNativeToolSelection resolve(
            String chatMode,
            ModelCapabilityProfile capabilityProfile,
            boolean nativeProjectActionDisabled) {
        Map<String, String> capabilitySummary = capabilitySummary(capabilityProfile);
        if ("discuss".equalsIgnoreCase(ChatMode.resolveValue(new ChatMode(chatMode)))) {
            return ChatNativeToolSelection.disabled("chat_mode_discuss", capabilitySummary);
        }
        if (featureFlagService == null || !featureFlagService.useProjectActionEvents()) {
            return ChatNativeToolSelection.disabled("project_action_disabled", capabilitySummary);
        }
        if (!featureFlagService.useProjectActionNativeTools()) {
            return ChatNativeToolSelection.disabled("native_tools_disabled", capabilitySummary);
        }
        if (nativeProjectActionDisabled) {
            return ChatNativeToolSelection.disabled("provider_model_native_disabled", capabilitySummary);
        }
        List<ProjectActionToolDescriptor> descriptors = ProjectActionToolDescriptors.BASIC_SET;
        ProjectActionValidationResult validation = projectActionValidator == null
                ? ProjectActionValidationResult.accepted()
                : projectActionValidator.validateMinimalToolDescriptorSet(descriptors);
        if (validation != null && validation.isRejected()) {
            log.warn("ProjectAction native descriptor rejected: code={}, message={}",
                    validation.getCode(), validation.getMessage());
            return ChatNativeToolSelection.disabled("native_tool_descriptor_invalid", capabilitySummary);
        }
        boolean strictMode = capabilityProfile != null
                && capabilityProfile.getStrictToolCalling() == CapabilitySupport.SUPPORTED;
        return ChatNativeToolSelection.enabled(
                descriptors,
                strictMode,
                capabilitySummary,
                toolSchemaHash(descriptors));
    }

    /**
     * 汇总模型能力诊断字段；这些字段不会作为 native 主路径硬门槛。
     */
    private Map<String, String> capabilitySummary(ModelCapabilityProfile capabilityProfile) {
        Map<String, String> summary = new LinkedHashMap<>();
        if (capabilityProfile == null) {
            summary.put("toolCalling", String.valueOf(CapabilitySupport.UNKNOWN));
            summary.put("strictToolCalling", String.valueOf(CapabilitySupport.UNKNOWN));
            summary.put("toolCallStreaming", String.valueOf(CapabilitySupport.UNKNOWN));
            summary.put("jsonSchemaResponse", String.valueOf(CapabilitySupport.UNKNOWN));
            return summary;
        }
        summary.put("toolCalling", String.valueOf(capabilityProfile.getToolCalling()));
        summary.put("strictToolCalling", String.valueOf(capabilityProfile.getStrictToolCalling()));
        summary.put("toolCallStreaming", String.valueOf(capabilityProfile.getToolCallStreaming()));
        summary.put("jsonSchemaResponse", String.valueOf(capabilityProfile.getJsonSchemaResponse()));
        return summary;
    }

    /**
     * 将基础工具集合聚合成一个稳定 hash，便于一次模型调用记录完整 schema 摘要。
     */
    private String toolSchemaHash(List<ProjectActionToolDescriptor> descriptors) {
        String hashesJson = descriptors == null ? "[]" : descriptors.stream()
                .map(ProjectActionToolDescriptor::getSchemaHash)
                .map(hash -> "\"" + hash + "\"")
                .collect(Collectors.joining(",", "[", "]"));
        return ProjectActionToolDescriptors.schemaHash(hashesJson);
    }
}
