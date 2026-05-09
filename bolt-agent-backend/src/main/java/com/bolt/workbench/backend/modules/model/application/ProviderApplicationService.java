package com.bolt.workbench.backend.modules.model.application;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.constants.CookieNames;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.model.api.dto.ProviderSettingDto;
import com.bolt.workbench.backend.modules.model.contract.parser.ProviderSettingCookieParser;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelProviderRegistry;
import com.bolt.workbench.backend.modules.model.domain.ProviderInfo;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CompositeCredentialResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

import static com.bolt.workbench.backend.common.exception.BizGuards.details;

@Service
@RequiredArgsConstructor
public class ProviderApplicationService {

    private final ModelProviderRegistry modelProviderRegistry;
    private final CompositeCredentialResolver compositeCredentialResolver;
    private final ProviderSettingCookieParser providerSettingCookieParser;

    public List<ModelProvider> allProviders() {
        return modelProviderRegistry.allProviders();
    }

    public ModelProvider defaultProvider() {
        return modelProviderRegistry.defaultProvider();
    }

    public ProviderInfo defaultProviderInfo() {
        return defaultProvider().providerInfo();
    }

    public List<ProviderInfo> allProviderInfos() {
        return allProviders().stream()
                .map(ModelProvider::providerInfo)
                .toList();
    }

    public ModelProvider requireProvider(String name) {
        return modelProviderRegistry.findByName(name)
                .orElseThrow(() -> new BizException(
                        ErrorCodes.INVALID_PROVIDER,
                        "Provider not found",
                        details("provider", name)));
    }

    public ProviderCredentialContext resolveCredentialContext(
            String providerName,
            RequestContext requestContext,
            Map<String, Object> requestBody) {
        ModelProvider provider = requireProvider(providerName);
        return compositeCredentialResolver.resolve(provider.name(), requestContext, requestBody, provider.runtimeConfig());
    }

    public Map<String, ProviderSettingDto> resolveProviderSettings(RequestContext requestContext) {
        if (requestContext == null || requestContext.getCookies() == null) {
            return Map.of();
        }
        return providerSettingCookieParser.parseRawSettings(requestContext.getCookies().get(CookieNames.PROVIDERS));
    }
}
