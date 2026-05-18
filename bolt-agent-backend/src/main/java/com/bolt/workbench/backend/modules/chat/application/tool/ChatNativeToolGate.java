package com.bolt.workbench.backend.modules.chat.application.tool;

import com.bolt.workbench.backend.common.flag.FeatureFlagService;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionValidator;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptor;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptors;
import com.bolt.workbench.backend.modules.chat.domain.projectaction.ProjectActionValidationResult;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * T07 第二阶段：Chat 主链路 native tool calling 灰度闸门。
 * 在模型调用准备点统一裁决“走 native 路径”还是“回退 T05 legacy normalize”。
 */
@Slf4j
@Service
public class ChatNativeToolGate {

    /** 复用 FeatureFlagService 的 useProjectActionNativeTools() 作为 flag 必要条件。 */
    private final FeatureFlagService featureFlagService;

    /**
     * T07 第三阶段：出闸前对 MINIMAL_SET 做一次 schema/名称冻结校验，避免向 LLM 下发不完整 descriptors。
     * 测试构造或缺少注入时可为 null，运行时仅在 null 时跳过校验并保留 disabled 兜底语义。
     */
    private final ProjectActionValidator projectActionValidator;

    /**
     * 主用构造函数：Spring 注入 flag 服务 + validator，二者均为本闸门的关键依赖。
     */
    @Autowired
    public ChatNativeToolGate(
            FeatureFlagService featureFlagService,
            ProjectActionValidator projectActionValidator) {
        this.featureFlagService = featureFlagService;
        this.projectActionValidator = projectActionValidator;
    }

    /**
     * 兼容构造函数：保留 T07 第二阶段无 validator 的注入签名，仅为渐进迁移使用，校验在运行时降级为跳过。
     */
    public ChatNativeToolGate(FeatureFlagService featureFlagService) {
        this(featureFlagService, null);
    }

    /**
     * 根据当前模型能力画像裁决 native tool calling 闸门是否开启。
     * flag 关闭、profile 缺失或能力非 SUPPORTED 时一律返回 disabled 让调用方回退 legacy normalize。
     */
    public ChatNativeToolSelection select(ModelCapabilityProfile profile) {
        return select(profile == null ? null : profile.getToolCalling());
    }

    /**
     * 重载：直接基于 toolCalling 能力枚举裁决，便于 PreparedExecution 已展开 capability 时复用。
     */
    public ChatNativeToolSelection select(CapabilitySupport toolCalling) {
        if (!isFlagEnabled()) {
            return ChatNativeToolSelection.disabled();
        }
        if (!ModelCapabilityProfile.isNativeToolCallingSupported(toolCalling)) {
            return ChatNativeToolSelection.disabled();
        }
        List<ProjectActionToolDescriptor> minimalSet = ProjectActionToolDescriptors.MINIMAL_SET;
        // T07 第三阶段：让 validator 在最后一刻确认 MINIMAL_SET 完整性，拒绝则强制退到 legacy normalize。
        if (projectActionValidator != null) {
            ProjectActionValidationResult validation =
                    projectActionValidator.validateMinimalToolDescriptorSet(minimalSet);
            if (validation != null && validation.isRejected()) {
                log.warn(
                        "[T07] native tool descriptor set rejected, fallback to legacy normalize: code={}, message={}",
                        validation.getCode(),
                        validation.getMessage());
                return ChatNativeToolSelection.disabled();
            }
        }
        return ChatNativeToolSelection.enabled(minimalSet);
    }

    /**
     * 隔离 flag 读取，便于子类或测试在必要时单独覆盖灰度策略。
     */
    protected boolean isFlagEnabled() {
        return featureFlagService != null && featureFlagService.useProjectActionNativeTools();
    }
}
