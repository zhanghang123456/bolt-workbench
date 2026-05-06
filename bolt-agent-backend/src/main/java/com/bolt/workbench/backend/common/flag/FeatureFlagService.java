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

    private String resolvePolicy(String policy) {
        if (SPRING.equalsIgnoreCase(policy)) {
            return SPRING;
        }
        return LEGACY;
    }
}
