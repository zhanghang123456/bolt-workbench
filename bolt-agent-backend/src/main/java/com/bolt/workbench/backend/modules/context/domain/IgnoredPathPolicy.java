package com.bolt.workbench.backend.modules.context.domain;

import java.util.Locale;

/**
 * 集中承载旧项目 ignore 规则，确保 available file 过滤只在一个地方定义。
 */
public class IgnoredPathPolicy {

    /**
     * 按 C03 对 relative path 做显式规则匹配，避免在不同任务中散落重复判断。
     */
    public boolean isIgnored(String relativePath) {
        String normalizedPath = normalize(relativePath);
        String fileName = fileNameOf(normalizedPath);
        String lowerFileName = fileName.toLowerCase(Locale.ROOT);

        return startsWithDirectory(normalizedPath, "node_modules")
                || startsWithDirectory(normalizedPath, ".git")
                || startsWithDirectory(normalizedPath, "dist")
                || startsWithDirectory(normalizedPath, "build")
                || startsWithDirectory(normalizedPath, ".next")
                || startsWithDirectory(normalizedPath, "coverage")
                || startsWithDirectory(normalizedPath, ".cache")
                || startsWithDirectory(normalizedPath, ".vscode")
                || startsWithDirectory(normalizedPath, ".idea")
                || lowerFileName.endsWith(".log")
                || ".ds_store".equals(lowerFileName)
                || lowerFileName.startsWith("npm-debug.log")
                || lowerFileName.startsWith("yarn-debug.log")
                || lowerFileName.startsWith("yarn-error.log")
                || lowerFileName.endsWith("lock.json")
                || lowerFileName.endsWith("lock.yml");
    }

    private boolean startsWithDirectory(String relativePath, String directoryName) {
        return relativePath.equals(directoryName) || relativePath.startsWith(directoryName + "/");
    }

    private String normalize(String relativePath) {
        return relativePath == null ? "" : relativePath.replace('\\', '/').replaceAll("/{2,}", "/").replaceFirst("^/+", "");
    }

    private String fileNameOf(String relativePath) {
        int separatorIndex = relativePath.lastIndexOf('/');
        if (separatorIndex < 0) {
            return relativePath;
        }
        return relativePath.substring(separatorIndex + 1);
    }
}
