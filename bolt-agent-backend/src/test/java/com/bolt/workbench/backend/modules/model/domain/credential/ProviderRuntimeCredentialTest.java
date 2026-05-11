package com.bolt.workbench.backend.modules.model.domain.credential;

import com.fasterxml.jackson.annotation.JsonIgnoreType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProviderRuntimeCredentialTest {

    @Test
    void shouldDeclareJsonIgnoreBoundary() {
        // 类级忽略标记是序列化边界的第一道防线，后续响应对象可直接复用。
        ProviderRuntimeCredential credential = ProviderRuntimeCredential.builder()
                .provider("OpenAI")
                .source(CredentialSource.REQUEST_BODY)
                .credentialRefId("request-openai")
                .secretHint("sk-...1234")
                .apiKey("sk-live-secret")
                .header("Authorization", "Bearer sk-live-secret")
                .build();

        assertTrue(credential.hasApiKey());
        assertTrue(ProviderRuntimeCredential.class.isAnnotationPresent(JsonIgnoreType.class));
    }

    @Test
    void shouldExcludePlaintextSecretFromToString() {
        // toString 只允许保留安全摘要，避免调试输出误带明文 key。
        ProviderRuntimeCredential credential = ProviderRuntimeCredential.builder()
                .provider("OpenAI")
                .source(CredentialSource.REQUEST_BODY)
                .credentialRefId("request-openai")
                .secretHint("sk-...1234")
                .apiKey("sk-live-secret")
                .build();

        String text = credential.toString();

        assertTrue(text.contains("sk-...1234"));
        assertFalse(text.contains("sk-live-secret"));
    }
}
