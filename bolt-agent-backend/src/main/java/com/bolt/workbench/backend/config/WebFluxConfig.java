package com.bolt.workbench.backend.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.codec.ServerCodecConfigurer;
import org.springframework.web.reactive.config.WebFluxConfigurer;

@Configuration
public class WebFluxConfig implements WebFluxConfigurer {

    @Override
    public void configureHttpMessageCodecs(ServerCodecConfigurer configurer) {
        // Keep WebFlux defaults, but reserve a stable entry point for SSE/codec tuning in later phases.
        configurer.defaultCodecs().maxInMemorySize(2 * 1024 * 1024);
    }
}
