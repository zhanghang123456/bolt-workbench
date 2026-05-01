package com.bolt.workbench.backend.modules.context.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.bolt.workbench.backend.config.ContextConfig;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ContextPropertiesTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withUserConfiguration(ContextConfig.class);

    @Test
    void shouldBindDefaultContextProperties() {
        contextRunner.run(context -> {
            ContextProperties properties = context.getBean(ContextProperties.class);
            assertThat(properties.isEnabledDefault()).isTrue();
            assertThat(properties.isStrictFileSelection()).isFalse();
            assertThat(properties.getMaxContextFiles()).isEqualTo(5);
            assertThat(properties.getRecentMessageWindow()).isEqualTo(3);
            assertThat(properties.getMaxFileSizeChars()).isEqualTo(120000);
        });
    }

    @Test
    void shouldOverrideContextPropertiesFromConfiguration() {
        contextRunner
                .withPropertyValues(
                        "bolt.context.enabled-default=false",
                        "bolt.context.strict-file-selection=true",
                        "bolt.context.max-context-files=7",
                        "bolt.context.recent-message-window=4",
                        "bolt.context.max-file-size-chars=240000")
                .run(context -> {
                    ContextProperties properties = context.getBean(ContextProperties.class);
                    assertThat(properties.isEnabledDefault()).isFalse();
                    assertThat(properties.isStrictFileSelection()).isTrue();
                    assertThat(properties.getMaxContextFiles()).isEqualTo(7);
                    assertThat(properties.getRecentMessageWindow()).isEqualTo(4);
                    assertThat(properties.getMaxFileSizeChars()).isEqualTo(240000);
                });
    }
}
