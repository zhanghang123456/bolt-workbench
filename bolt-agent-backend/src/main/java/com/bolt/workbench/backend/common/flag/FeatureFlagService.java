package com.bolt.workbench.backend.common.flag;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class FeatureFlagService {

    private static final String SPRING = "spring";
    private static final String LEGACY = "legacy";

    private final FeatureRoutePolicy featureRoutePolicy;

    public boolean useSpringForModels() {
        return SPRING.equals(resolvePolicy(featureRoutePolicy.getModels()));
    }

    public boolean useSpringForLlmCall() {
        return SPRING.equals(resolvePolicy(featureRoutePolicy.getLlmcall()));
    }

    public boolean useSpringForEnhancer() {
        return SPRING.equals(resolvePolicy(featureRoutePolicy.getEnhancer()));
    }

    public boolean useSpringForChat() {
        return SPRING.equals(resolvePolicy(featureRoutePolicy.getChat()));
    }

    public boolean usePromptAdmin() {
        return SPRING.equals(resolvePolicy(featureRoutePolicy.getPromptAdmin()));
    }

    /**
     * ProjectAction v1 总开关：控制是否输出 / 消费 structured projectAction 事件。
     * 默认关闭；仅允许通过 application.yml / 环境变量启动时配置。
     */
    public boolean useProjectActionEvents() {
        return featureRoutePolicy.isProjectActionEnabled();
    }

    /**
     * 是否解析 legacy {@code <boltArtifact>} 产出 ProjectAction 事件，需同时满足 {@link #useProjectActionEvents()}。
     */
    public boolean useProjectActionLegacyNormalize() {
        return featureRoutePolicy.isProjectActionLegacyNormalizeEnabled();
    }

    /**
     * 是否启用 ProjectAction repair / extraction 路径。
     */
    public boolean useProjectActionRepair() {
        return featureRoutePolicy.isProjectActionRepairEnabled();
    }

    /**
     * 是否启用 native tool calling 路径。
     */
    public boolean useProjectActionNativeTools() {
        return featureRoutePolicy.isProjectActionNativeToolsEnabled();
    }

    private String resolvePolicy(String policy) {
        if (SPRING.equalsIgnoreCase(policy)) {
            return SPRING;
        }
        return LEGACY;
    }
}
