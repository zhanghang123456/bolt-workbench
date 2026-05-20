package com.bolt.workbench.backend.modules.model.infrastructure.credential;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * 统一生成 secret hint 与安全占位，避免各 resolver 自行处理时泄露明文。
 */
@Component
public class CredentialRedactor {

    public static final String REDACTED = "[REDACTED]";

    private static final Pattern BEARER_TOKEN_PATTERN = Pattern.compile("(?i)Bearer\\s+[^\\s,;\\]})]+");
    private static final Pattern OPENAI_STYLE_KEY_PATTERN = Pattern.compile("\\bsk-[A-Za-z0-9_\\-]{8,}\\b");
    private static final Pattern GOOGLE_STYLE_KEY_PATTERN = Pattern.compile("\\bAIza[A-Za-z0-9_\\-]{8,}\\b");
    private static final Pattern GITHUB_STYLE_KEY_PATTERN = Pattern.compile("\\bgh[pousr]_[A-Za-z0-9_]{8,}\\b");
    private static final List<Pattern> SECRET_PATTERNS = List.of(
            BEARER_TOKEN_PATTERN,
            OPENAI_STYLE_KEY_PATTERN,
            GOOGLE_STYLE_KEY_PATTERN,
            GITHUB_STYLE_KEY_PATTERN);
    private static final List<String> SENSITIVE_KEY_TOKENS = List.of(
            "apiKey",
            "api_key",
            "authorization",
            "accessToken",
            "secret",
            "credential",
            "token");
    private static final List<String> NON_SECRET_TOKEN_METRIC_KEYS = List.of(
            "inputtokens",
            "outputtokens",
            "totaltokens",
            "estimatedtokens",
            "estimatedinputtokens",
            "estimatedsummarytokens",
            "estimatedfilestokens",
            "estimatedbuffertokens",
            "tokenestimate",
            "maxtokens",
            "maxtokenallowed",
            "maxoutputtokens",
            "maxcompletiontokens");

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

    /**
     * 对日志、错误响应和 stream payload 中的常见 key 形态做统一替换。
     */
    public String redact(String value) {
        if (value == null || value.isBlank()) {
            return value;
        }
        String redacted = value;
        for (Pattern pattern : SECRET_PATTERNS) {
            redacted = pattern.matcher(redacted).replaceAll(REDACTED);
        }
        return redacted;
    }

    /**
     * 递归清洗 metadata/details/snapshot 等 JSON 结构，敏感 key 直接替换为安全占位。
     */
    public Object sanitize(Object value) {
        if (value instanceof String text) {
            return redact(text);
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> sanitized = new LinkedHashMap<>();
            map.forEach((key, item) -> {
                String keyText = String.valueOf(key);
                sanitized.put(keyText, isSensitiveKey(keyText) ? REDACTED : sanitize(item));
            });
            return sanitized;
        }
        if (value instanceof Collection<?> collection) {
            return collection.stream().map(this::sanitize).toList();
        }
        return value;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> sanitizeMap(Map<String, Object> value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        return (Map<String, Object>) sanitize(value);
    }

    /**
     * 只把凭证语义的 key 视为敏感，token 统计类字段必须保留原值供持久化列解析。
     */
    private boolean isSensitiveKey(String key) {
        if (key == null) {
            return false;
        }
        String normalized = key.toLowerCase(Locale.ROOT).replace("_", "").replace("-", "");
        if (NON_SECRET_TOKEN_METRIC_KEYS.contains(normalized)) {
            return false;
        }
        return SENSITIVE_KEY_TOKENS.stream()
                .map(token -> token.toLowerCase(Locale.ROOT).replace("_", "").replace("-", ""))
                .anyMatch(normalized::contains);
    }
}
