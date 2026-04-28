package com.bolt.workbench.backend.modules.model.domain;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ModelListResult {

    private List<ModelInfo> modelList;
    private List<ProviderInfo> providers;
    private ProviderInfo defaultProvider;
}
