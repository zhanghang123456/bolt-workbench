package com.bolt.workbench.backend.modules.llm.application.prompt;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class PromptPropertiesTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withUserConfiguration(TestPromptPropertiesConfig.class);

    @Test
    void shouldBindDefaultPromptPropertiesWithoutDbOnlyChatMain() {
        contextRunner.run(context -> {
            PromptProperties properties = context.getBean(PromptProperties.class);

            assertThat(properties.getRepository().getPrimary()).isEqualTo(PromptProperties.RepositoryMode.COMPOSITE);
            assertThat(properties.getRepository().getFallback()).isEqualTo(PromptProperties.RepositoryMode.IN_MEMORY);
            assertThat(properties.getCache().isEnabled()).isTrue();
            assertThat(properties.getSnapshot().isEnabled()).isTrue();
            assertThat(properties.getSnapshot().isStoreRenderedContent()).isFalse();
            assertThat(properties.getSnapshot().isRedactSensitiveVariables()).isTrue();
            assertThat(properties.getSnapshot().getSensitiveKeys()).contains("apiKey", "authorization", "token");
            assertThat(properties.getResolution().isAllowDraft()).isFalse();
            assertThat(properties.getBootstrap().isEnabled()).isTrue();
            assertThat(properties.getBootstrap().isSeedOnEmpty()).isTrue();
            assertThat(properties.getBootstrap().isStrict()).isFalse();
            assertThat(properties.getChatMain().getSource()).isEqualTo(PromptProperties.ChatMainSource.IN_MEMORY);
            assertThat(properties.getChatMain().getRuntimeConstraints().isEnabled()).isFalse();
            assertThat(properties.getChatMain().getDatabaseInstructions().isEnabled()).isFalse();
            assertThat(properties.getChatMain().getScaffoldPolicy().isEnabled()).isFalse();
        });
    }

    @Test
    void shouldOverridePromptPropertiesFromConfiguration() {
        contextRunner
                .withPropertyValues(
                        "bolt.prompt.repository.primary=in-memory",
                        "bolt.prompt.cache.enabled=false",
                        "bolt.prompt.snapshot.store-rendered-content=true",
                        "bolt.prompt.snapshot.strict=true",
                        "bolt.prompt.resolution.environment=prod",
                        "bolt.prompt.resolution.allow-draft=true",
                        "bolt.prompt.bootstrap.seed-on-empty=false",
                        "bolt.prompt.bootstrap.strict=true",
                        "bolt.prompt.chat-main.source=composite",
                        "bolt.prompt.chat-main.runtime-constraints.enabled=true",
                        "bolt.prompt.chat-main.database-instructions.enabled=true",
                        "bolt.prompt.chat-main.scaffold-policy.enabled=true")
                .run(context -> {
                    PromptProperties properties = context.getBean(PromptProperties.class);

                    assertThat(properties.getRepository().getPrimary()).isEqualTo(PromptProperties.RepositoryMode.IN_MEMORY);
                    assertThat(properties.getCache().isEnabled()).isFalse();
                    assertThat(properties.getSnapshot().isStoreRenderedContent()).isTrue();
                    assertThat(properties.getSnapshot().isStrict()).isTrue();
                    assertThat(properties.getResolution().getEnvironment()).isEqualTo("prod");
                    assertThat(properties.getResolution().isAllowDraft()).isTrue();
                    assertThat(properties.getBootstrap().isSeedOnEmpty()).isFalse();
                    assertThat(properties.getBootstrap().isStrict()).isTrue();
                    assertThat(properties.getChatMain().getSource()).isEqualTo(PromptProperties.ChatMainSource.COMPOSITE);
                    assertThat(properties.getChatMain().getRuntimeConstraints().isEnabled()).isTrue();
                    assertThat(properties.getChatMain().getDatabaseInstructions().isEnabled()).isTrue();
                    assertThat(properties.getChatMain().getScaffoldPolicy().isEnabled()).isTrue();
                });
    }

    @Test
    void shouldBindDatabasePrimaryChatMainSource() {
        contextRunner
                .withPropertyValues("bolt.prompt.chat-main.source=database-primary")
                .run(context -> {
                    PromptProperties properties = context.getBean(PromptProperties.class);

                    assertThat(properties.getChatMain().getSource()).isEqualTo(PromptProperties.ChatMainSource.DATABASE_PRIMARY);
                });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(PromptProperties.class)
    static class TestPromptPropertiesConfig {
    }
}
