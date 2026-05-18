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

    private final ProjectAction projectAction = new ProjectAction();

    public ProjectAction getProjectAction() {
        return projectAction;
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

    /**
     * ProjectAction v1 灰度子树：4 个独立布尔开关，按契约固化在 `bolt.backend.project-action.*`。
     * 业务代码禁止直接读取本结构，统一通过 {@code FeatureFlagService.useProjectAction*()} 暴露。
     */
    public static class ProjectAction {

        /** 是否输出 / 消费 structured projectAction 事件总开关。 */
        private boolean enabled = false;

        private final LegacyNormalize legacyNormalize = new LegacyNormalize();
        private final Repair repair = new Repair();
        private final NativeTools nativeTools = new NativeTools();

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public LegacyNormalize getLegacyNormalize() {
            return legacyNormalize;
        }

        public Repair getRepair() {
            return repair;
        }

        public NativeTools getNativeTools() {
            return nativeTools;
        }

        /** 是否解析 legacy {@code <boltArtifact>} 并生成 ProjectAction 结构化事件。 */
        public static class LegacyNormalize {
            private boolean enabled = false;

            public boolean isEnabled() {
                return enabled;
            }

            public void setEnabled(boolean enabled) {
                this.enabled = enabled;
            }
        }

        /** 是否启用 ProjectAction repair / extraction。 */
        public static class Repair {
            private boolean enabled = false;

            public boolean isEnabled() {
                return enabled;
            }

            public void setEnabled(boolean enabled) {
                this.enabled = enabled;
            }
        }

        /** 是否启用 native tool calling。 */
        public static class NativeTools {
            private boolean enabled = false;

            public boolean isEnabled() {
                return enabled;
            }

            public void setEnabled(boolean enabled) {
                this.enabled = enabled;
            }
        }
    }
}
