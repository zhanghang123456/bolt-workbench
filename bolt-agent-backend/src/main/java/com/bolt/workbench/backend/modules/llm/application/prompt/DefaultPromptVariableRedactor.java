package com.bolt.workbench.backend.modules.llm.application.prompt;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;

/**
 * 默认变量脱敏：敏感 key 替换为固定标记，长文本截断。
 */
@RequiredArgsConstructor
public class DefaultPromptVariableRedactor implements PromptVariableRedactor {

    private static final String REDACTED = "[REDACTED]";

    private final PromptProperties promptProperties;

    @Override
    public Map<String, Object> redact(Map<String, Object> variables) {
        if (variables == null || variables.isEmpty() || !promptProperties.getSnapshot().isStoreVariables()) {
            return Map.of();
        }
        Map<String, Object> redacted = new LinkedHashMap<>();
        variables.forEach((key, value) -> redacted.put(key, redactValue(key, value)));
        return Map.copyOf(redacted);
    }

    private Object redactValue(String key, Object value) {
        if (value == null) {
            return null;
        }
        if (promptProperties.getSnapshot().isRedactSensitiveVariables() && isSensitiveKey(key)) {
            return REDACTED;
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> nested = new LinkedHashMap<>();
            map.forEach((nestedKey, nestedValue) -> nested.put(String.valueOf(nestedKey), redactValue(String.valueOf(nestedKey), nestedValue)));
            return Map.copyOf(nested);
        }
        if (value instanceof Iterable<?> iterable) {
            java.util.List<Object> list = new java.util.ArrayList<>();
            iterable.forEach(item -> list.add(redactValue(key, item)));
            return ListCopy.copyOf(list);
        }
        String text = String.valueOf(value);
        int maxLength = promptProperties.getSnapshot().getMaxVariableValueLength();
        if (maxLength > 0 && text.length() > maxLength) {
            return text.substring(0, maxLength) + "...[TRUNCATED]";
        }
        return value;
    }

    private boolean isSensitiveKey(String key) {
        if (key == null) {
            return false;
        }
        String normalized = key.toLowerCase(Locale.ROOT);
        return promptProperties.getSnapshot().getSensitiveKeys().stream()
                .map(value -> value.toLowerCase(Locale.ROOT))
                .anyMatch(normalized::contains);
    }

    private static final class ListCopy {
        static java.util.List<Object> copyOf(java.util.List<Object> list) {
            return java.util.List.copyOf(list);
        }
    }
}
