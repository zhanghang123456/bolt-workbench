package com.bolt.workbench.backend.config;

import com.bolt.workbench.backend.infrastructure.cache.CacheKeyPolicy;
import com.bolt.workbench.backend.infrastructure.cache.RedisCacheConfig;
import com.bolt.workbench.backend.modules.chat.application.state.ChatRunStateGateway;
import com.bolt.workbench.backend.modules.chat.infrastructure.state.ChatRunStateProperties;
import com.bolt.workbench.backend.modules.chat.infrastructure.state.FailSafeChatRunStateGateway;
import com.bolt.workbench.backend.modules.chat.infrastructure.state.InMemoryChatRunStateGateway;
import com.bolt.workbench.backend.modules.chat.infrastructure.state.RedisChatRunStateGateway;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * ChatRun lock/cancel 装配入口：支持 memory 与 redis 模式，并统一提供 Redis 故障降级。
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ChatRunStateProperties.class)
public class ChatRunStateConfig {

    @Bean
    public InMemoryChatRunStateGateway inMemoryChatRunStateGateway(RedisCacheConfig redisCacheConfig) {
        return new InMemoryChatRunStateGateway(redisCacheConfig);
    }

    /**
     * ChatRun 状态优先使用 Redis；未装配 Redis 客户端时回退到内存网关。
     */
    @Bean
    public ChatRunStateGateway chatRunStateGateway(
            ChatRunStateProperties properties,
            InMemoryChatRunStateGateway memoryGateway,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            CacheKeyPolicy cacheKeyPolicy,
            RedisCacheConfig redisCacheConfig
    ) {
        if (properties.getMode() == ChatRunStateProperties.Mode.MEMORY) {
            return memoryGateway;
        }
        StringRedisTemplate redisTemplate = redisTemplateProvider.getIfAvailable();
        RedisChatRunStateGateway redisGateway = redisTemplate == null
                ? null
                : new RedisChatRunStateGateway(redisTemplate, cacheKeyPolicy, redisCacheConfig);
        if (redisGateway == null) {
            log.warn("ChatRun state mode={} but Redis gateway bean unavailable, fallback to memory mode.", properties.getMode());
            return memoryGateway;
        }
        return new FailSafeChatRunStateGateway(redisGateway, memoryGateway);
    }
}
