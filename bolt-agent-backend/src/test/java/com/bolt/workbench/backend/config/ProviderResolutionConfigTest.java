package com.bolt.workbench.backend.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ProviderResolutionConfigTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(ConfigurationPropertiesAutoConfiguration.class))
                    .withUserConfiguration(ProviderResolutionConfig.class);

    /**
     * 验证默认配置与契约推荐值一致，避免无配置时优先级和开关漂移。
     */
    @Test
    void shouldBindDefaultProviderResolutionConfig() {
        contextRunner.run(context -> {
            ProviderResolutionConfig config = context.getBean(ProviderResolutionConfig.class);
            assertThat(config.getLegacyPriority()).isEqualTo(ProviderResolutionConfig.LegacyPriority.AFTER_PROFILE);
            assertThat(config.isAllowRequestBodyCredential()).isTrue();
            assertThat(config.isAllowCookieCredential()).isTrue();
            assertThat(config.isAllowHeaderCredential()).isTrue();
        });
    }

    /**
     * 验证外部配置可关闭 legacy 路径，供后续灰度阶段精确控制兼容行为。
     */
    @Test
    void shouldOverrideProviderResolutionConfig() {
        contextRunner.withPropertyValues(
                        "bolt.provider.resolution.legacy-priority=disabled",
                        "bolt.provider.resolution.allow-request-body-credential=false",
                        "bolt.provider.resolution.allow-cookie-credential=false",
                        "bolt.provider.resolution.allow-header-credential=false")
                .run(context -> {
                    ProviderResolutionConfig config = context.getBean(ProviderResolutionConfig.class);
                    assertThat(config.getLegacyPriority()).isEqualTo(ProviderResolutionConfig.LegacyPriority.DISABLED);
                    assertThat(config.isAllowRequestBodyCredential()).isFalse();
                    assertThat(config.isAllowCookieCredential()).isFalse();
                    assertThat(config.isAllowHeaderCredential()).isFalse();
                });
    }
}
