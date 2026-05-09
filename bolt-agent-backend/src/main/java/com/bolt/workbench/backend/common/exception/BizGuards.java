package com.bolt.workbench.backend.common.exception;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Small guard helpers for predictable business validation and nullable-safe details.
 */
public final class BizGuards {

    private BizGuards() {
    }

    public static <T> T requireNonNull(T value, String message) {
        if (value == null) {
            throw new InvalidRequestException(message);
        }
        return value;
    }

    public static String requireText(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new InvalidRequestException(message);
        }
        return value;
    }

    public static Map<String, Object> details(String key, Object value) {
        return details(key, value, new Object[0]);
    }

    public static Map<String, Object> details(String key, Object value, Object... additionalKeyValues) {
        Map<String, Object> details = new LinkedHashMap<>();
        putDetail(details, key, value);
        if (additionalKeyValues == null || additionalKeyValues.length == 0) {
            return Collections.unmodifiableMap(details);
        }
        if (additionalKeyValues.length % 2 != 0) {
            throw new IllegalArgumentException("details requires key-value pairs");
        }
        for (int index = 0; index < additionalKeyValues.length; index += 2) {
            Object detailKey = additionalKeyValues[index];
            if (!(detailKey instanceof String stringKey)) {
                throw new IllegalArgumentException("details key must be a String");
            }
            putDetail(details, stringKey, additionalKeyValues[index + 1]);
        }
        return Collections.unmodifiableMap(details);
    }

    public static Map<String, Object> emptyDetails() {
        return Map.of();
    }

    private static void putDetail(Map<String, Object> details, String key, Object value) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("details key must not be blank");
        }
        details.put(key, value);
    }
}
