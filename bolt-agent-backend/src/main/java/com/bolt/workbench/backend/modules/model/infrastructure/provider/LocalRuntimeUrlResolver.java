package com.bolt.workbench.backend.modules.model.infrastructure.provider;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public class LocalRuntimeUrlResolver {

    private final Environment environment;

    public LocalRuntimeUrlResolver(Environment environment) {
        this.environment = environment;
    }

    public String resolve(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            return baseUrl;
        }
        if (!isDocker()) {
            return baseUrl;
        }
        return baseUrl
                .replace("localhost", "host.docker.internal")
                .replace("127.0.0.1", "host.docker.internal");
    }

    private boolean isDocker() {
        String systemValue = System.getenv("RUNNING_IN_DOCKER");
        if ("true".equalsIgnoreCase(systemValue)) {
            return true;
        }
        return "true".equalsIgnoreCase(environment.getProperty("RUNNING_IN_DOCKER"));
    }
}
