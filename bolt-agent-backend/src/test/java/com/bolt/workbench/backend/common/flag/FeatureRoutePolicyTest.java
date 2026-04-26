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
        FeatureRoutePolicy policy = new FeatureRoutePolicy(config);
        FeatureFlagService service = new FeatureFlagService(policy);

        assertTrue(service.useSpringForModels());
        assertFalse(service.useSpringForLlmCall());
        assertFalse(service.useSpringForEnhancer());
        assertTrue(service.useSpringForChat());
    }
}
