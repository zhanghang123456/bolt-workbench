package com.bolt.workbench.backend.modules.llm.application.prompt;

import java.time.Duration;
import java.util.List;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Prompt 版本化模块配置，默认以项目内置模板作为正常来源，数据库 registry 作为显式启用的覆盖路径。
 */
@Data
@ConfigurationProperties(prefix = "bolt.prompt")
public class PromptProperties {
    private Repository repository = new Repository();
    private Cache cache = new Cache();
    private Snapshot snapshot = new Snapshot();
    private Resolution resolution = new Resolution();
    private Bootstrap bootstrap = new Bootstrap();
    private ChatMain chatMain = new ChatMain();

    @Data
    public static class Repository {
        private RepositoryMode primary = RepositoryMode.IN_MEMORY;
        private RepositoryMode fallback = RepositoryMode.DATABASE_PRIMARY;
    }

    public enum RepositoryMode {
        IN_MEMORY,
        COMPOSITE,
        DATABASE_PRIMARY
    }

    @Data
    public static class Cache {
        private boolean enabled = true;
        private Duration localTtl = Duration.ofMinutes(5);
        private Duration redisTtl = Duration.ofMinutes(30);
    }

    @Data
    public static class Snapshot {
        private boolean enabled = true;
        private boolean storeRenderedContent = false;
        private boolean storeVariables = true;
        private boolean redactSensitiveVariables = true;
        private int maxVariableValueLength = 4000;
        private boolean strict = false;
        private List<String> sensitiveKeys = List.of(
                "apiKey",
                "accessToken",
                "refreshToken",
                "password",
                "secret",
                "authorization",
                "cookie",
                "supabaseKey",
                "providerCredential",
                "token");
    }

    @Data
    public static class Resolution {
        private String environment = "default";
        private boolean allowDraft = false;
    }

    @Data
    public static class Bootstrap {
        private boolean enabled = false;
        private boolean seedOnEmpty = true;
        private boolean strict = false;
    }

    @Data
    public static class ChatMain {
        private Fragment runtimeConstraints = new Fragment();
        private Fragment databaseInstructions = new Fragment();
        private Fragment scaffoldPolicy = new Fragment();
    }

    @Data
    public static class Fragment {
        /**
         * Chat main fragment 灰度开关，默认关闭以保持 legacy system prompt 字节不变。
         */
        private boolean enabled = false;
    }

}
