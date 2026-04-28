package com.bolt.workbench.backend.modules.model.domain;

import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;

import java.util.List;

public interface DynamicModelProvider extends ModelProvider {

    List<ModelInfo> fetchDynamicModels(ProviderCredentialContext context, boolean forceRefresh);
}
