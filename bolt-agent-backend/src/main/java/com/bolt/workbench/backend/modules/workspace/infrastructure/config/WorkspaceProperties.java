package com.bolt.workbench.backend.modules.workspace.infrastructure.config;

import java.nio.file.Path;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 统一承载 workspace 文件存储根目录配置，避免路径常量散落在业务代码中。
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "bolt.workspace")
public class WorkspaceProperties {

    private Storage storage = new Storage();

    @Getter
    @Setter
    public static class Storage {

        private Path root = Path.of(".bolt", "workspaces");
    }
}
