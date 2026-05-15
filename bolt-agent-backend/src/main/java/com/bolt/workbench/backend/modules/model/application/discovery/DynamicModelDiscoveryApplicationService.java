package com.bolt.workbench.backend.modules.model.application.discovery;

import com.bolt.workbench.backend.modules.model.application.ModelCatalogQuery;
import com.bolt.workbench.backend.modules.model.domain.ModelDiscoveryResult;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;

/**
 * 动态模型发现应用入口，统一承接目录查询中的 provider runtime 与 adapter 调用流程。
 */
public interface DynamicModelDiscoveryApplicationService {

    ModelDiscoveryResult discover(ModelProvider provider, ModelCatalogQuery query);
}
