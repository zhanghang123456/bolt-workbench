package com.bolt.workbench.backend.modules.model.infrastructure.credential;

import org.springframework.stereotype.Component;

/**
 * 统一生成 secret hint 与安全占位，避免各 resolver 自行处理时泄露明文。
 */
@Component
public class CredentialRedactor {

    /**
     * 把明文 secret 压缩成固定 hint，仅保留前缀与末尾少量字符用于排查。
     */
    public String toSecretHint(String secret) {
        if (secret == null || secret.isBlank()) {
            return null;
        }
        String trimmed = secret.trim();
        if (trimmed.length() <= 4) {
            return "***";
        }
        return trimmed.substring(0, Math.min(3, trimmed.length())) + "..." + trimmed.substring(trimmed.length() - 2);
    }
}
