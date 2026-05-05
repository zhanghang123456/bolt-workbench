package com.bolt.workbench.backend.config;

import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.application.prompt.PromptProperties;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.converter.PromptTemplatePersistenceConverter;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.mapper.AgentPromptTemplateMapper;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.mapper.AgentPromptTemplateVersionMapper;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.repository.MyBatisPromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.CompositePromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.InMemoryPromptTemplateRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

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
     * MyBatis 仓储负责读取 prompt 主表与版本表的默认版本。
     */
    @Bean
    public MyBatisPromptTemplateRepository myBatisPromptTemplateRepository(
            AgentPromptTemplateMapper templateMapper,
            AgentPromptTemplateVersionMapper versionMapper,
            PromptTemplatePersistenceConverter converter
    ) {
        return new MyBatisPromptTemplateRepository(templateMapper, versionMapper, converter);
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
}
