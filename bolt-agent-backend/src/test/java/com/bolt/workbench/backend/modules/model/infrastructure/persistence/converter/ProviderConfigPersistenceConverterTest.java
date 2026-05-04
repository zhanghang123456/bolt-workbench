package com.bolt.workbench.backend.modules.model.infrastructure.persistence.converter;

import com.bolt.workbench.backend.infrastructure.persistence.json.JsonColumnMapper;
import com.bolt.workbench.backend.modules.model.domain.ProviderConfigRecord;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProviderConfigPersistenceConverterTest {

    @Test
    void shouldDropSensitiveMetadataBeforePersistence() {
        ProviderConfigPersistenceConverter converter = new ProviderConfigPersistenceConverter(
                new JsonColumnMapper(new ObjectMapper()));
        ProviderConfigRecord record = ProviderConfigRecord.builder()
                .provider("OpenAI")
                .baseUrl("https://api.openai.com/v1")
                .enabled(true)
                .source("test")
                .metadata(Map.of(
                        "apiKey", "sk-should-not-persist",
                        "token_hint", "abc",
                        "region", "us-east-1"))
                .build();

        String metadataJson = converter.toPo(record).getMetadataJson();

        assertFalse(metadataJson.contains("sk-should-not-persist"));
        assertFalse(metadataJson.contains("token_hint"));
        assertTrue(metadataJson.contains("region"));
    }
}

