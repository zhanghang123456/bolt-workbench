package com.bolt.workbench.backend.modules.model.application.discovery;

/**
 * 模型目录加载来源，固定 Redis -> PG snapshot -> static catalog 的可观察结果。
 */
public enum ModelCatalogLoadSource {
    REDIS_CACHE,
    PG_SNAPSHOT,
    STATIC_CATALOG,
    RUNTIME_DISCOVERY
}
