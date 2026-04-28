package com.bolt.workbench.backend.modules.model.domain;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ProviderInfo {

    private String name;
    private List<ModelInfo> staticModels;
    private String apiKeyLink;
    private String labelForGetApiKey;
    private String icon;
}
