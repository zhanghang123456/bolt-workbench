package com.bolt.workbench.backend.config;

import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.InMemoryPromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptChecksumCalculator;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptVariableSchemaParser;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptVariableValidator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Prompt 装配固定为项目内置模板，彻底切断 DB/version/cache/snapshot 运行时注入。
 */
@Configuration(proxyBeanMethods = false)
public class PromptTemplateRepositoryConfig {

    /**
     * 内存仓储承载当前阶段全部 prompt 事实，避免主链路再依赖数据库覆盖。
     */
    @Bean
    public InMemoryPromptTemplateRepository inMemoryPromptTemplateRepository() {
        return new InMemoryPromptTemplateRepository();
    }

    /**
     * 对业务只暴露单一内存仓储接口，保证 chat/enhancer 都走同一模板事实源。
     */
    @Bean
    @Primary
    public PromptTemplateRepository promptTemplateRepository(InMemoryPromptTemplateRepository inMemoryRepository) {
        return inMemoryRepository;
    }

    @Bean
    public PromptVariableSchemaParser promptVariableSchemaParser() {
        return new PromptVariableSchemaParser();
    }

    @Bean
    public PromptVariableValidator promptVariableValidator(PromptVariableSchemaParser schemaParser) {
        return new PromptVariableValidator(schemaParser);
    }

    @Bean
    public PromptChecksumCalculator promptChecksumCalculator() {
        return new PromptChecksumCalculator();
    }
}
