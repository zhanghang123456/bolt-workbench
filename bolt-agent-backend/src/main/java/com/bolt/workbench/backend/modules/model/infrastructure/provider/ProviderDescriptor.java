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
    private String apiKeyLink;
    private String labelForGetApiKey;
    private String icon;
    private ProviderCapabilities capabilities;
}
