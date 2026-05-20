package com.bolt.workbench.backend.modules.model.infrastructure.credential;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import org.junit.jupiter.api.Test;

class CredentialRedactorTest {

    /**
     * token 统计字段不是凭证字段，脱敏时必须保留数值供后续持久化列解析。
     */
    @Test
    void shouldKeepTokenMetricFieldsWhileRedactingCredentials() {
        CredentialRedactor redactor = new CredentialRedactor();

        Map<String, Object> sanitized = redactor.sanitizeMap(Map.of(
                "apiKey", "AIzaSecretValueForTest12345",
                "estimatedInputTokens", 123,
                "totalTokens", 456,
                "tokenEstimate", 78));

        assertEquals(CredentialRedactor.REDACTED, sanitized.get("apiKey"));
        assertEquals(123, sanitized.get("estimatedInputTokens"));
        assertEquals(456, sanitized.get("totalTokens"));
        assertEquals(78, sanitized.get("tokenEstimate"));
    }
}
