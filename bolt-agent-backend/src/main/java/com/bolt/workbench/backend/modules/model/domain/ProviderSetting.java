package com.bolt.workbench.backend.modules.model.domain;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ProviderSetting {

    private Boolean enabled;
    private String baseUrl;
    private String openAiLikeApiModels;
}
