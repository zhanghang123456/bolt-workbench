package com.bolt.workbench.backend.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.bolt.workbench.backend.modules.model.application.credential.ProviderCredentialResolverProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ProviderResolutionConfigTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(ConfigurationPropertiesAutoConfiguration.class))
                    .withUserConfiguration(ProviderResolutionConfig.class, ProviderCredentialResolverProperties.class);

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
            ProviderCredentialResolverProperties credential = context.getBean(ProviderCredentialResolverProperties.class);
            assertThat(credential.isProfileEnabled()).isTrue();
            assertThat(credential.isEnvEnabled()).isTrue();
            assertThat(credential.isDefaultEnabled()).isTrue();
            assertThat(credential.getLegacy().isHeaderEnabled()).isTrue();
            assertThat(credential.getLegacy().isCookieEnabled()).isTrue();
            assertThat(credential.getLegacy().isRequestBodyEnabled()).isTrue();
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
                        "bolt.provider.resolution.allow-header-credential=false",
                        "bolt.provider.credential.profile-enabled=false",
                        "bolt.provider.credential.env-enabled=false",
                        "bolt.provider.credential.default-enabled=false",
                        "bolt.provider.credential.legacy.header-enabled=false",
                        "bolt.provider.credential.legacy.cookie-enabled=false",
                        "bolt.provider.credential.legacy.request-body-enabled=false")
                .run(context -> {
                    ProviderResolutionConfig config = context.getBean(ProviderResolutionConfig.class);
                    assertThat(config.getLegacyPriority()).isEqualTo(ProviderResolutionConfig.LegacyPriority.DISABLED);
                    assertThat(config.isAllowRequestBodyCredential()).isFalse();
                    assertThat(config.isAllowCookieCredential()).isFalse();
                    assertThat(config.isAllowHeaderCredential()).isFalse();
                    ProviderCredentialResolverProperties credential = context.getBean(ProviderCredentialResolverProperties.class);
                    assertThat(credential.isProfileEnabled()).isFalse();
                    assertThat(credential.isEnvEnabled()).isFalse();
                    assertThat(credential.isDefaultEnabled()).isFalse();
                    assertThat(credential.getLegacy().isHeaderEnabled()).isFalse();
                    assertThat(credential.getLegacy().isCookieEnabled()).isFalse();
                    assertThat(credential.getLegacy().isRequestBodyEnabled()).isFalse();
                });
    }
}
