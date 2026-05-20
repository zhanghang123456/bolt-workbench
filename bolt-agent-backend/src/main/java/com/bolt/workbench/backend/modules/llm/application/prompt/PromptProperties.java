package com.bolt.workbench.backend.modules.llm.application.prompt;

import java.time.Duration;
import java.util.List;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Prompt 版本化模块配置，默认保持现有内存模板路径与兼容 fallback。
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
        private RepositoryMode primary = RepositoryMode.COMPOSITE;
        private RepositoryMode fallback = RepositoryMode.IN_MEMORY;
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
        private boolean enabled = true;
        private boolean seedOnEmpty = true;
        private boolean strict = false;
    }

    @Data
    public static class ChatMain {
        private ChatMainSource source = ChatMainSource.IN_MEMORY;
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

    public enum ChatMainSource {
        IN_MEMORY,
        COMPOSITE,
        DATABASE_PRIMARY
    }
}
