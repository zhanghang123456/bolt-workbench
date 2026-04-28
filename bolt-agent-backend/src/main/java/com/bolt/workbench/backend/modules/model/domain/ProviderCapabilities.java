package com.bolt.workbench.backend.modules.model.domain;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ProviderCapabilities {

    private boolean supportsDynamicModels;
    private boolean supportsStreaming;
    private boolean supportsToolCalling;
    private boolean supportsCustomBaseUrl;
    private boolean supportsLocalRuntime;
    private boolean openAiCompatible;
}
