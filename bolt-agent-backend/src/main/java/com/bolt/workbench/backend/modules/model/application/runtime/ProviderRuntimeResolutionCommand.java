package com.bolt.workbench.backend.modules.model.application.runtime;

import com.bolt.workbench.backend.common.dto.ProviderConfigRefDto;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityRequirement;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.NoArgsConstructor;
import lombok.Value;

/**
 * 聚合运行时解析所需输入，避免调用方在多处重复拼装 provider/profile/credential 参数。
 */
@Value
@Builder(toBuilder = true)
@NoArgsConstructor(force = true)
@AllArgsConstructor
public class ProviderRuntimeResolutionCommand {

    RequestContext requestContext;
    ModelSelection modelSelection;
    ProviderConfigRefDto providerConfigRef;
    ProviderRuntimeUseCase useCase;
    ModelCapabilityRequirement capabilityRequirement;
    String validationMode;
    @Builder.Default
    Map<String, Object> requestOptions = new LinkedHashMap<>();
    @Builder.Default
    Map<String, Object> requestBody = new LinkedHashMap<>();
}
