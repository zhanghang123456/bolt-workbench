package com.bolt.workbench.backend;

import com.bolt.workbench.backend.config.FeatureFlagConfig;
import com.bolt.workbench.backend.config.LlmPolicyConfig;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties({FeatureFlagConfig.class, LlmPolicyConfig.class})
public class BootstrapApplication {

    public static void main(String[] args) {
        SpringApplication.run(BootstrapApplication.class, args);
    }
}
