package com.bolt.workbench.backend.config;

import com.bolt.workbench.backend.infrastructure.persistence.support.ReactivePersistenceExecutor;
import com.bolt.workbench.backend.modules.llm.application.prompt.DefaultPromptPublicationApplicationService;
import com.bolt.workbench.backend.modules.llm.application.prompt.DefaultPromptRenderService;
import com.bolt.workbench.backend.modules.llm.application.prompt.DefaultPromptResolutionService;
import com.bolt.workbench.backend.modules.llm.application.prompt.DefaultPromptSnapshotApplicationService;
import com.bolt.workbench.backend.modules.llm.application.prompt.DefaultPromptVariableRedactor;
import com.bolt.workbench.backend.modules.llm.application.prompt.PromptBindingMatcher;
import com.bolt.workbench.backend.modules.llm.application.prompt.PromptCacheInvalidator;
import com.bolt.workbench.backend.modules.llm.application.prompt.PromptProperties;
import com.bolt.workbench.backend.modules.llm.application.prompt.PromptPublicationApplicationService;
import com.bolt.workbench.backend.modules.llm.application.prompt.PromptRenderService;
import com.bolt.workbench.backend.modules.llm.application.prompt.PromptResolutionService;
import com.bolt.workbench.backend.modules.llm.application.prompt.PromptRolloutPolicy;
import com.bolt.workbench.backend.modules.llm.application.prompt.PromptSnapshotApplicationService;
import com.bolt.workbench.backend.modules.llm.application.prompt.PromptSnapshotMetadataBuilder;
import com.bolt.workbench.backend.modules.llm.application.prompt.PromptSpecificityScorer;
import com.bolt.workbench.backend.modules.llm.application.prompt.PromptVariableRedactor;
import com.bolt.workbench.backend.modules.llm.domain.PromptBindingRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderSnapshotRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersionRepository;
import com.bolt.workbench.backend.modules.llm.infrastructure.cache.CompositePromptCache;
import com.bolt.workbench.backend.modules.llm.infrastructure.cache.LocalPromptCache;
import com.bolt.workbench.backend.modules.llm.infrastructure.cache.PromptCache;
import com.bolt.workbench.backend.modules.llm.infrastructure.cache.PromptCacheKeyPolicy;
import com.bolt.workbench.backend.modules.llm.infrastructure.cache.RedisPromptCache;
import com.bolt.workbench.backend.modules.llm.infrastructure.cache.RedisPromptCacheInvalidator;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.repository.MyBatisPromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.CompositePromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.DatabasePromptTemplateBootstrapSeeder;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.InMemoryPromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptChecksumCalculator;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptVariableSchemaParser;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptVariableValidator;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.StringRedisTemplate;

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

    @Bean
    public PromptBindingMatcher promptBindingMatcher() {
        return new PromptBindingMatcher();
    }

    @Bean
    public PromptRolloutPolicy promptRolloutPolicy() {
        return new PromptRolloutPolicy();
    }

    @Bean
    public PromptSpecificityScorer promptSpecificityScorer() {
        return new PromptSpecificityScorer();
    }

    @Bean
    public PromptCacheKeyPolicy promptCacheKeyPolicy() {
        return new PromptCacheKeyPolicy();
    }

    @Bean
    public LocalPromptCache localPromptCache() {
        return new LocalPromptCache();
    }

    @Bean
    @ConditionalOnBean(StringRedisTemplate.class)
    public RedisPromptCache redisPromptCache(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        return new RedisPromptCache(redisTemplate, objectMapper);
    }

    @Bean
    @Primary
    public PromptCache promptCache(
            LocalPromptCache localPromptCache,
            ObjectProvider<RedisPromptCache> redisPromptCacheProvider
    ) {
        RedisPromptCache redisPromptCache = redisPromptCacheProvider.getIfAvailable();
        return redisPromptCache == null ? localPromptCache : new CompositePromptCache(redisPromptCache, localPromptCache);
    }

    @Bean
    public PromptCacheInvalidator promptCacheInvalidator(PromptCache promptCache) {
        return new RedisPromptCacheInvalidator(promptCache);
    }

    @Bean
    public PromptResolutionService promptResolutionService(
            PromptProperties promptProperties,
            MyBatisPromptTemplateRepository databaseTemplateRepository,
            InMemoryPromptTemplateRepository inMemoryTemplateRepository,
            PromptBindingRepository bindingRepository,
            PromptTemplateVersionRepository versionRepository,
            PromptCache promptCache,
            PromptCacheKeyPolicy cacheKeyPolicy,
            PromptBindingMatcher bindingMatcher,
            PromptRolloutPolicy rolloutPolicy,
            PromptSpecificityScorer specificityScorer
    ) {
        return new DefaultPromptResolutionService(
                promptProperties,
                databaseTemplateRepository,
                inMemoryTemplateRepository,
                bindingRepository,
                versionRepository,
                promptCache,
                cacheKeyPolicy,
                bindingMatcher,
                rolloutPolicy,
                specificityScorer);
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
    public PromptRenderService promptRenderService(
            PromptVariableValidator variableValidator,
            PromptVariableSchemaParser schemaParser,
            PromptChecksumCalculator checksumCalculator
    ) {
        return new DefaultPromptRenderService(variableValidator, schemaParser, checksumCalculator);
    }

    @Bean
    public PromptVariableRedactor promptVariableRedactor(PromptProperties promptProperties) {
        return new DefaultPromptVariableRedactor(promptProperties);
    }

    @Bean
    public PromptSnapshotMetadataBuilder promptSnapshotMetadataBuilder() {
        return new PromptSnapshotMetadataBuilder();
    }

    @Bean
    public PromptSnapshotApplicationService promptSnapshotApplicationService(
            PromptProperties promptProperties,
            PromptRenderSnapshotRepository snapshotRepository,
            PromptVariableRedactor variableRedactor,
            PromptSnapshotMetadataBuilder metadataBuilder,
            ReactivePersistenceExecutor persistenceExecutor
    ) {
        return new DefaultPromptSnapshotApplicationService(
                promptProperties,
                snapshotRepository,
                variableRedactor,
                metadataBuilder,
                persistenceExecutor);
    }

    @Bean
    public PromptPublicationApplicationService promptPublicationApplicationService(
            PromptTemplateRepository promptTemplateRepository,
            PromptTemplateVersionRepository versionRepository,
            PromptBindingRepository bindingRepository,
            PromptRenderSnapshotRepository snapshotRepository,
            PromptCacheInvalidator cacheInvalidator,
            PromptChecksumCalculator checksumCalculator
    ) {
        return new DefaultPromptPublicationApplicationService(
                promptTemplateRepository,
                versionRepository,
                bindingRepository,
                snapshotRepository,
                cacheInvalidator,
                checksumCalculator);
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
