package com.bolt.workbench.backend.modules.context.infrastructure.workspace;

import com.bolt.workbench.backend.modules.context.domain.WorkspaceFilePath;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 负责 `/home/project` 绝对路径与相对路径之间的统一转换，避免后续协议层自行拼路径。
 */
@Component
public class WorkspacePathNormalizer {

    static final String WORKSPACE_ROOT = "/home/project";
    private static final String WORKSPACE_PREFIX = WORKSPACE_ROOT + "/";

    /**
     * 统一输出双路径模型，保证索引内部同时保留 absolute 与 relative 视图。
     */
    public WorkspaceFilePath normalize(String path) {
        String absolutePath = toAbsolutePath(path);
        String relativePath = toRelativePath(path);
        return new WorkspaceFilePath(absolutePath, relativePath);
    }

    /**
     * 将旧前端可能传入的 relative path 归一化为 `/home/project` 下的 absolute path。
     */
    public String toAbsolutePath(String path) {
        String normalized = sanitize(path);
        if (WORKSPACE_ROOT.equals(normalized) || normalized.startsWith(WORKSPACE_PREFIX)) {
            return normalized;
        }

        String relativePath = stripLeadingSlashes(normalized);
        if (!StringUtils.hasText(relativePath)) {
            return WORKSPACE_ROOT;
        }
        return WORKSPACE_PREFIX + relativePath;
    }

    /**
     * 将旧前端的 absolute path 归一化为协议使用的 relative path。
     */
    public String toRelativePath(String path) {
        String normalized = sanitize(path);
        if (WORKSPACE_ROOT.equals(normalized)) {
            return "";
        }
        if (normalized.startsWith(WORKSPACE_PREFIX)) {
            return normalized.substring(WORKSPACE_PREFIX.length());
        }
        return stripLeadingSlashes(normalized);
    }

    private String sanitize(String path) {
        if (!StringUtils.hasText(path)) {
            throw new IllegalArgumentException("workspace path must not be blank");
        }

        String normalized = path.trim().replace('\\', '/').replaceAll("/{2,}", "/");
        if (normalized.length() > WORKSPACE_ROOT.length() && normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    private String stripLeadingSlashes(String path) {
        return path.replaceFirst("^/+", "");
    }
}
