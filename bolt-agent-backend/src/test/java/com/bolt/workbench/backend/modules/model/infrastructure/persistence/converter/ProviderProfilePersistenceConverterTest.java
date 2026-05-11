package com.bolt.workbench.backend.modules.model.infrastructure.persistence.converter;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.infrastructure.persistence.json.JsonColumnMapper;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.domain.credential.ProviderCredentialRef;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class ProviderProfilePersistenceConverterTest {

    /**
     * 验证默认 credential 关联只保存引用与安全摘要，不把疑似密钥属性写入 JSON 列。
     */
    @Test
    void shouldDropSensitiveCredentialAttributesBeforePersistence() {
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        ProviderProfilePersistenceConverter converter = new ProviderProfilePersistenceConverter(
                new JsonColumnMapper(objectMapper),
                objectMapper);

        String attributesJson = converter.toCredentialPo(
                        1L,
                        2L,
                        ProviderCredentialRef.builder()
                                .referenceId("cred-openai-default")
                                .credentialSource(CredentialSource.SYSTEM_SECRET)
                                .secretHint("sk-...1234")
                                .managed(true)
                                .legacy(false)
                                .attribute("apiKey", "sk-live-secret")
                                .attribute("token_hint", "should-drop")
                                .attribute("region", "us-east-1")
                                .build(),
                        null,
                        null,
                        null)
                .getAttributesJson();

        assertFalse(attributesJson.contains("sk-live-secret"));
        assertFalse(attributesJson.contains("token_hint"));
        assertTrue(attributesJson.contains("region"));
    }
}
