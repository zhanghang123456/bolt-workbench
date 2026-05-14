package com.bolt.workbench.backend.modules.model.domain.provider;

/**
 * Provider 模型目录发现模式，由 Provider 元数据统一驱动，避免业务代码散落 provider 名称特判。
 */
public enum ModelDiscoveryMode {

    /**
     * 动态目录发现必须先解析到 credential。
     */
    CREDENTIAL_REQUIRED,

    /**
     * 动态目录接口可公开访问，缺 credential 仍可尝试发现。
     */
    PUBLIC,

    /**
     * 本地运行时目录发现，不要求 credential。
     */
    LOCAL,

    /**
     * 仅使用静态或能力目录，不执行动态发现。
     */
    STATIC_ONLY
}
