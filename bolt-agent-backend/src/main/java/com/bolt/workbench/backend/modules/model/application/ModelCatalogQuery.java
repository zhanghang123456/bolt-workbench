package com.bolt.workbench.backend.modules.model.application;

import com.bolt.workbench.backend.common.dto.RequestContext;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ModelCatalogQuery {

    private RequestContext requestContext;
    private boolean forceRefresh;
}
