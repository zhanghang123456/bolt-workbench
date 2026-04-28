package com.bolt.workbench.backend.modules.model.domain;

import java.util.List;
import java.util.Optional;

public interface ModelProviderRegistry {

    List<ModelProvider> allProviders();

    ModelProvider defaultProvider();

    Optional<ModelProvider> findByName(String name);
}
