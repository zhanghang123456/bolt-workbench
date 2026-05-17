package com.bolt.workbench.backend.modules.model.application.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Collection;
import java.util.Map;

/**
 * 测试侧敏感信息扫描工具，用于统一断言 metadata、错误与 metrics tag 不含凭证明文。
 */
final class CredentialLeakageAssertionSupport {

    private static final String[] FORBIDDEN_FRAGMENTS = {
            "sk-live-secret",
            "Bearer sk-live-secret",
            "Authorization",
            "apiKey",
            "token-secret",
            "cookie-secret"
    };

    private CredentialLeakageAssertionSupport() {
    }

    /**
     * 将对象安全转成字符串后扫描高敏片段，避免每个测试重复维护黑名单。
     */
    static void assertNoCredentialLeakage(Object value) {
        String text = String.valueOf(value);
        for (String fragment : FORBIDDEN_FRAGMENTS) {
            assertThat(text).doesNotContain(fragment);
        }
    }

    /**
     * 扫描集合与映射结构，覆盖审计 metadata 和 meter tag 的常见载体。
     */
    static void assertNoCredentialLeakage(Collection<?> values) {
        assertNoCredentialLeakage(String.valueOf(values));
    }

    static void assertNoCredentialLeakage(Map<?, ?> values) {
        assertNoCredentialLeakage(String.valueOf(values));
    }
}
