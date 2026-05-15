package com.bolt.workbench.backend.modules.model.application.discovery;

import com.bolt.workbench.backend.modules.model.application.ModelCatalogQuery;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import lombok.Builder;
import lombok.Value;

/**
 * 动态模型发现命令对象，避免 discovery 入口继续扩散散落参数。
 */
@Value
@Builder
public class DynamicModelDiscoveryCommand {

    ModelProvider provider;
    ModelCatalogQuery query;
}
