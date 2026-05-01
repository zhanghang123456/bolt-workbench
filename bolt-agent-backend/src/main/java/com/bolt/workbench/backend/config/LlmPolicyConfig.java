package com.bolt.workbench.backend.config;

import com.bolt.workbench.backend.modules.llm.domain.ReasoningModelPolicy;
import com.bolt.workbench.backend.modules.llm.domain.TokenLimitPolicy;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 统一承载 LLM 调用的 token 上限与 provider 默认值，避免策略散落在应用服务中。
 */
@Data
@Configuration
@ConfigurationProperties(prefix = "bolt.llm")
public class LlmPolicyConfig {

    private Integer maxTokens = 128000;
    private Integer fallbackCompletionTokenCap = 16384;
    private Map<String, Integer> completionLimits = new LinkedHashMap<>();

    /**
     * TokenLimitPolicy 直接复用配置绑定结果，保证 provider completion limit 来自 application.yml。
     */
    @Bean
    public TokenLimitPolicy tokenLimitPolicy() {
        return new TokenLimitPolicy(this);
    }

    @Bean
    public ReasoningModelPolicy reasoningModelPolicy() {
        return new ReasoningModelPolicy();
    }
}
