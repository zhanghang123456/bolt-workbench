package com.bolt.workbench.backend.common.flag;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.config.FeatureFlagConfig;
import org.junit.jupiter.api.Test;

class FeatureRoutePolicyTest {

    @Test
    void shouldUseSpringOnlyForExplicitSpringValue() {
        FeatureFlagConfig config = new FeatureFlagConfig();
        config.getRoutePolicy().setModels("spring");
        config.getRoutePolicy().setLlmcall("legacy");
        config.getRoutePolicy().setEnhancer("invalid-value");
        config.getRoutePolicy().setChat("SPRING");
        config.getRoutePolicy().setPromptAdmin("spring");
        FeatureRoutePolicy policy = new FeatureRoutePolicy(config);
        FeatureFlagService service = new FeatureFlagService(policy);

        assertTrue(service.useSpringForModels());
        assertFalse(service.useSpringForLlmCall());
        assertFalse(service.useSpringForEnhancer());
        assertTrue(service.useSpringForChat());
        assertTrue(service.usePromptAdmin());
    }

    /**
     * 验证 chat 路由默认回退到 legacy，只有显式 spring 才会放行 Spring controller。
     */
    @Test
    void shouldFallbackChatRouteToLegacyByDefault() {
        FeatureFlagConfig config = new FeatureFlagConfig();
        FeatureRoutePolicy policy = new FeatureRoutePolicy(config);
        FeatureFlagService service = new FeatureFlagService(policy);

        assertFalse(service.useSpringForChat());

        config.getRoutePolicy().setChat("unknown");
        assertFalse(service.useSpringForChat());
    }

    @Test
    void shouldDisablePromptAdminByDefault() {
        FeatureFlagConfig config = new FeatureFlagConfig();
        FeatureRoutePolicy policy = new FeatureRoutePolicy(config);
        FeatureFlagService service = new FeatureFlagService(policy);

        assertFalse(service.usePromptAdmin());

        config.getRoutePolicy().setPromptAdmin("unknown");
        assertFalse(service.usePromptAdmin());
    }
}
