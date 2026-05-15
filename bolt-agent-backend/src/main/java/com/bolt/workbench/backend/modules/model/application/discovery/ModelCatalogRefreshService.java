package com.bolt.workbench.backend.modules.model.application.discovery;

import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import java.util.List;

/**
 * 动态模型发现成功后的 ModelCatalog 刷新入口。
 */
public interface ModelCatalogRefreshService {

    /**
     * 将成功发现的模型 upsert 到能力目录；失败场景不得删除历史目录记录。
     */
    void refreshDiscoveredModels(String provider, List<ModelInfo> models);
}
