package com.bolt.workbench.backend.modules.model.infrastructure.provider;

import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelProviderRegistry;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class StaticProviderRegistry implements ModelProviderRegistry {

    private final List<ModelProvider> providers;
    private final Map<String, ModelProvider> providersByName;

    public StaticProviderRegistry(List<ModelProvider> providers) {
        this.providers = List.copyOf(providers == null ? List.of() : providers);
        this.providersByName = new LinkedHashMap<>();
        for (ModelProvider provider : this.providers) {
            providersByName.put(provider.name(), provider);
        }
    }

    @Override
    public List<ModelProvider> allProviders() {
        return new ArrayList<>(providers);
    }

    @Override
    public ModelProvider defaultProvider() {
        if (providers.isEmpty()) {
            throw new IllegalStateException("No providers registered");
        }
        return providers.getFirst();
    }

    @Override
    public Optional<ModelProvider> findByName(String name) {
        String canonical = ProviderNameAliases.canonicalize(name);
        return Optional.ofNullable(providersByName.get(canonical));
    }
}
