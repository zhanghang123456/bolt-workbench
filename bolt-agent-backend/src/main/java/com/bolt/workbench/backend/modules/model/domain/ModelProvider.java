package com.bolt.workbench.backend.modules.model.domain;

import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderRuntimeConfig;

import java.util.List;

public interface ModelProvider {

    String name();

    List<ModelInfo> staticModels();

    ProviderInfo providerInfo();

    ProviderRuntimeConfig runtimeConfig();

    ProviderCapabilities capabilities();
}
