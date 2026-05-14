package com.bolt.workbench.backend.modules.model.infrastructure.provider;

import com.bolt.workbench.backend.modules.model.domain.ProviderCapabilities;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProviderDescriptor {

    private String name;
    private String displayName;
    @Builder.Default
    private Boolean enabled = true;
    @Builder.Default
    private Boolean implemented = true;
    @Builder.Default
    private Boolean openAiCompatible = false;
    @Builder.Default
    private Boolean localRuntime = false;
    private String apiKeyLink;
    private String labelForGetApiKey;
    private String icon;
    private ProviderCapabilities capabilities;
}
