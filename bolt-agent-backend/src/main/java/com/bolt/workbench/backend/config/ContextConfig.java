package com.bolt.workbench.backend.config;

import com.bolt.workbench.backend.modules.context.application.ContextProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 注册 Context 模块的配置绑定入口，避免后续实现各自重复声明 bolt.context 前缀。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ContextProperties.class)
public class ContextConfig {
}
