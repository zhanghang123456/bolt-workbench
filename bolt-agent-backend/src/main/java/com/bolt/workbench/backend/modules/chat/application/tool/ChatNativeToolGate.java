package com.bolt.workbench.backend.modules.chat.application.tool;

import com.bolt.workbench.backend.common.flag.FeatureFlagService;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionValidator;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 兼容旧注入点的 native mode 选择门面。
 * 实际语义委托 ProjectActionNativeModeResolver，不再表达文本项目协议 fallback。
 */
@Service
public class ChatNativeToolGate {

    /** 新选路器承载 native-only 规则，gate 仅为旧调用点保留。 */
    private final ProjectActionNativeModeResolver resolver;

    /**
     * 主用构造函数：Spring 注入 resolver，避免旧 gate 继续保留独立判断逻辑。
     */
    @Autowired
    public ChatNativeToolGate(ProjectActionNativeModeResolver resolver) {
        this.resolver = resolver;
    }

    /**
     * 兼容构造函数：测试或旧装配仍可传入 flag/validator，内部立即组装 resolver。
     */
    public ChatNativeToolGate(
            FeatureFlagService featureFlagService,
            ProjectActionValidator projectActionValidator) {
        this(new ProjectActionNativeModeResolver(featureFlagService, projectActionValidator));
    }

    /**
     * 兼容构造函数：保留无 validator 的旧测试签名，descriptor 校验在 resolver 内按空 validator 接受。
     */
    public ChatNativeToolGate(FeatureFlagService featureFlagService) {
        this(featureFlagService, null);
    }

    /**
     * 默认按 build 模式解析 native mode，保持旧调用点不传 chatMode 时的前端兼容默认。
     */
    public ChatNativeToolSelection select(ModelCapabilityProfile profile) {
        return resolver.resolve("build", profile);
    }

    /**
     * 重载：仅用于旧单测；toolCalling UNKNOWN 不阻断 native，能力只进入诊断摘要。
     */
    public ChatNativeToolSelection select(CapabilitySupport toolCalling) {
        ModelCapabilityProfile profile = ModelCapabilityProfile.unknown(null, null)
                .toBuilder()
                .toolCalling(toolCalling == null ? CapabilitySupport.UNKNOWN : toolCalling)
                .build();
        return select(profile);
    }
}
