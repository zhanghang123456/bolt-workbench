package com.bolt.workbench.backend.modules.model.api.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ModelsResponseDto {

    private List<ModelInfoDto> modelList;
    private List<ProviderInfoDto> providers;
    private ProviderInfoDto defaultProvider;
    private List<ProviderDiscoveryStatusDto> providerDiscovery;
}
