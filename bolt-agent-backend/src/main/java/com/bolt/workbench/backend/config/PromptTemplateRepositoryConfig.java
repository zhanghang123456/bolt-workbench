package com.bolt.workbench.backend.config;

import com.bolt.workbench.backend.modules.llm.application.prompt.PromptProperties;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.repository.MyBatisPromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.CompositePromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.DatabasePromptTemplateBootstrapSeeder;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.InMemoryPromptTemplateRepository;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Prompt 仓储装配配置，固定 DB 优先 + 内存回退策略。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PromptProperties.class)
public class PromptTemplateRepositoryConfig {

    /**
     * 内存仓储承载阶段内置模板，作为数据库不可用时的稳定 fallback。
     */
    @Bean
    public InMemoryPromptTemplateRepository inMemoryPromptTemplateRepository() {
        return new InMemoryPromptTemplateRepository();
    }

    /**
     * 对业务只暴露 PromptTemplateRepository 接口，实现 DB 优先 + 内存回退。
     */
    @Bean
    @Primary
    public PromptTemplateRepository promptTemplateRepository(
            MyBatisPromptTemplateRepository dbRepository,
            InMemoryPromptTemplateRepository inMemoryRepository
    ) {
        return new CompositePromptTemplateRepository(dbRepository, inMemoryRepository);
    }

    /**
     * 应用启动后执行 Prompt seed；失败默认只记录日志，避免破坏旧接口可用性。
     */
    @Bean
    public ApplicationListener<ApplicationReadyEvent> promptTemplateBootstrapSeedListener(
            DatabasePromptTemplateBootstrapSeeder seeder
    ) {
        return event -> seeder.seedIfConfigured();
    }
}
