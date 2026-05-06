package com.bolt.workbench.backend.config;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "bolt.backend")
public class FeatureFlagConfig {

    private final RoutePolicy routePolicy = new RoutePolicy();
    private final Credential credential = new Credential();

    public RoutePolicy getRoutePolicy() {
        return routePolicy;
    }

    public Credential getCredential() {
        return credential;
    }

    public static class RoutePolicy {

        private String models = "legacy";
        private String llmcall = "legacy";
        private String enhancer = "legacy";
        private String chat = "legacy";
        private String promptAdmin = "legacy";

        public String getModels() {
            return models;
        }

        public void setModels(String models) {
            this.models = models;
        }

        public String getLlmcall() {
            return llmcall;
        }

        public void setLlmcall(String llmcall) {
            this.llmcall = llmcall;
        }

        public String getEnhancer() {
            return enhancer;
        }

        public void setEnhancer(String enhancer) {
            this.enhancer = enhancer;
        }

        public String getChat() {
            return chat;
        }

        public void setChat(String chat) {
            this.chat = chat;
        }

        public String getPromptAdmin() {
            return promptAdmin;
        }

        public void setPromptAdmin(String promptAdmin) {
            this.promptAdmin = promptAdmin;
        }
    }

    public static class Credential {

        private List<String> priority = new ArrayList<>(List.of("request", "cookie", "config"));

        public List<String> getPriority() {
            return priority;
        }

        public void setPriority(List<String> priority) {
            this.priority = priority;
        }
    }
}
