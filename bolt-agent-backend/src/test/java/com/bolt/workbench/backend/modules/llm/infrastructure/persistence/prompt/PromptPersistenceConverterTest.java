package com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.infrastructure.persistence.json.JsonColumnMapper;
import com.bolt.workbench.backend.modules.llm.domain.PromptBinding;
import com.bolt.workbench.backend.modules.llm.domain.PromptBindingStatus;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderSnapshot;
import com.bolt.workbench.backend.modules.llm.domain.PromptRendererType;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersion;
import com.bolt.workbench.backend.modules.llm.domain.PromptVersionStatus;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.converter.PromptBindingPersistenceConverter;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.converter.PromptRenderSnapshotPersistenceConverter;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.converter.PromptTemplateVersionPersistenceConverter;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.entity.PromptBindingPo;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.entity.PromptRenderSnapshotPo;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.entity.PromptTemplateVersionPo;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PromptPersistenceConverterTest {

    private final JsonColumnMapper jsonColumnMapper = new JsonColumnMapper(new ObjectMapper());
    private final PromptTemplateVersionPersistenceConverter versionConverter =
            new PromptTemplateVersionPersistenceConverter(jsonColumnMapper);
    private final PromptBindingPersistenceConverter bindingConverter = new PromptBindingPersistenceConverter();
    private final PromptRenderSnapshotPersistenceConverter snapshotConverter =
            new PromptRenderSnapshotPersistenceConverter(jsonColumnMapper);

    @Test
    void shouldRoundTripVersionJsonFields() {
        PromptTemplateVersion version = PromptTemplateVersion.builder()
                .id("2001")
                .templateId(PromptTemplateId.of("1001"))
                .versionNo(2)
                .versionName("v2")
                .content("hello name")
                .rendererType(PromptRendererType.SIMPLE_PLACEHOLDER)
                .variableSchema(Map.of("name", Map.of("required", true)))
                .outputContract(Map.of("format", "text"))
                .contentHash("hash")
                .status(PromptVersionStatus.PUBLISHED)
                .createdBy("tester")
                .createdAt(OffsetDateTime.parse("2026-05-06T01:00:00+08:00"))
                .build();

        PromptTemplateVersionPo po = versionConverter.toPo(version);
        PromptTemplateVersion restored = versionConverter.toDomain(po);

        assertEquals("2001", restored.getId());
        assertEquals("1001", restored.getTemplateId().value());
        assertEquals(PromptRendererType.SIMPLE_PLACEHOLDER, restored.getRendererType());
        assertEquals(PromptVersionStatus.PUBLISHED, restored.getStatus());
        assertTrue(restored.getVariableSchema().containsKey("name"));
        assertEquals("text", restored.getOutputContract().get("format"));
    }

    @Test
    void shouldRoundTripBindingFields() {
        PromptBinding binding = PromptBinding.builder()
                .id("3001")
                .templateId(PromptTemplateId.of("1001"))
                .versionId("2001")
                .chatMode("build")
                .providerPattern("openai")
                .modelPattern("gpt-*")
                .locale("zh-CN")
                .environment("default")
                .featureFlag("prompt-v2")
                .priority(10)
                .rolloutPercentage(50)
                .status(PromptBindingStatus.ENABLED)
                .build();

        PromptBindingPo po = bindingConverter.toPo(binding);
        PromptBinding restored = bindingConverter.toDomain(po);

        assertEquals("3001", restored.getId());
        assertEquals("1001", restored.getTemplateId().value());
        assertEquals("2001", restored.getVersionId());
        assertEquals(PromptBindingStatus.ENABLED, restored.getStatus());
        assertEquals(50, restored.getRolloutPercentage());
    }

    @Test
    void shouldRoundTripSnapshotJsonAndRespectNullableRenderedContent() {
        PromptRenderSnapshot snapshot = PromptRenderSnapshot.builder()
                .id("4001")
                .runId("run-1")
                .conversationId("conversation-1")
                .templateKey("chat.main.system")
                .templateType(PromptTemplateType.CHAT_SYSTEM)
                .templateId(PromptTemplateId.of("1001"))
                .versionId("2001")
                .versionName("v2")
                .variablesJson(Map.of("safe", "value"))
                .metadataJson(Map.of("source", "test"))
                .renderedContent(null)
                .build();

        PromptRenderSnapshotPo po = snapshotConverter.toPo(snapshot);
        PromptRenderSnapshot restored = snapshotConverter.toDomain(po);

        assertEquals("4001", restored.getId());
        assertEquals(PromptTemplateType.CHAT_SYSTEM, restored.getTemplateType());
        assertEquals("value", restored.getVariablesJson().get("safe"));
        assertEquals("test", restored.getMetadataJson().get("source"));
        assertNull(restored.getRenderedContent());
    }
}
