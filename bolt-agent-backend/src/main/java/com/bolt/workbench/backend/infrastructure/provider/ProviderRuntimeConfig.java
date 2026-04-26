package com.bolt.workbench.backend.infrastructure.provider;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ProviderRuntimeConfig {

    private String provider;
    private String baseUrl;
    private Duration timeout;
    private Map<String, Object> extraConfig;
}
