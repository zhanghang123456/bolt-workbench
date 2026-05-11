package com.bolt.workbench.backend.modules.model.application;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityRequirement;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
public class ModelCatalogQuery {

    private RequestContext requestContext;
    private boolean forceRefresh;
    private String validationMode;
    private ModelCapabilityRequirement capabilityRequirement;

    /**
     * 保持旧调用方仍可只传请求上下文与刷新标记，避免兼容链路被新字段打断。
     */
    public ModelCatalogQuery(RequestContext requestContext, boolean forceRefresh) {
        this(requestContext, forceRefresh, null, ModelCapabilityRequirement.builder().build());
    }

    /**
     * 收口目录查询需要的能力校验上下文，避免 controller 层把校验参数散落传递。
     */
    public ModelCatalogQuery(
            RequestContext requestContext,
            boolean forceRefresh,
            String validationMode,
            ModelCapabilityRequirement capabilityRequirement) {
        this.requestContext = requestContext;
        this.forceRefresh = forceRefresh;
        this.validationMode = validationMode;
        this.capabilityRequirement = capabilityRequirement;
    }
}
