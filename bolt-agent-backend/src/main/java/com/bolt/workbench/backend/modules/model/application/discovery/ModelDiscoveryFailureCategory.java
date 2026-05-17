package com.bolt.workbench.backend.modules.model.application.discovery;

/**
 * 动态模型发现失败分类，供上层决定静态目录兜底而不是暴露原始异常。
 */
public enum ModelDiscoveryFailureCategory {
    UNSUPPORTED,
    CREDENTIAL_MISSING,
    CACHE_MISS,
    PROVIDER_ERROR,
    CACHE_ERROR,
    UNKNOWN
}
