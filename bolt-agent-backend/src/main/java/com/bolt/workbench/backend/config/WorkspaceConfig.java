package com.bolt.workbench.backend.config;

import com.bolt.workbench.backend.modules.workspace.infrastructure.config.WorkspaceProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 注册 workspace 模块的配置属性入口。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WorkspaceProperties.class)
public class WorkspaceConfig {
}
