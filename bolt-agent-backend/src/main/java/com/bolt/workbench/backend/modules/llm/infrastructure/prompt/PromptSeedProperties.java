package com.bolt.workbench.backend.modules.llm.infrastructure.prompt;

import com.bolt.workbench.backend.modules.llm.application.prompt.PromptProperties;

/**
 * Seed 执行时所需的最小配置视图，避免 seeder 直接读取无关配置项。
 */
public record PromptSeedProperties(boolean enabled, boolean seedOnEmpty, boolean strict) {

    public static PromptSeedProperties from(PromptProperties properties) {
        PromptProperties.Bootstrap bootstrap = properties.getBootstrap();
        return new PromptSeedProperties(
                bootstrap.isEnabled(),
                bootstrap.isSeedOnEmpty(),
                bootstrap.isStrict());
    }
}
