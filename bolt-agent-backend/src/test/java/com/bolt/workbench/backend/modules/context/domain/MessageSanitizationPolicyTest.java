package com.bolt.workbench.backend.modules.context.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.bolt.workbench.backend.modules.context.contract.parser.LegacyModelProviderMessageParser;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MessageSanitizationPolicyTest {

    private final MessageSanitizationPolicy policy =
            new MessageSanitizationPolicy(new LegacyModelProviderMessageParser());

    @Test
    void shouldRemoveLegacyModelAndProviderMarkersFromUserMessage() {
        ContextMessage sanitized = policy.sanitize(new ContextMessage(
                "user-1",
                ContextMessageRole.USER,
                "[Model: gpt-5]\n\n[Provider: OpenAI]\n\nBuild a form",
                List.of()));

        assertThat(sanitized.getContent()).isEqualTo("Build a form");
    }

    @Test
    void shouldRetainModelMarkerWhenProviderAppearsBeforeModelInLegacyOrder() {
        ContextMessage sanitized = policy.sanitize(new ContextMessage(
                "user-2",
                ContextMessageRole.USER,
                "[Provider: OpenAI]\n\n[Model: gpt-5]\n\nBuild a form",
                List.of()));

        assertThat(sanitized.getContent()).isEqualTo("[Model: gpt-5]\n\nBuild a form");
    }

    @Test
    void shouldSanitizeAllUserTextPartsAndPreserveNonTextParts() {
        ContextMessage sanitized = policy.sanitize(new ContextMessage(
                "user-3",
                ContextMessageRole.USER,
                List.of(
                        Map.of("type", "text", "text", "[Model: gpt-5]\n\n[Provider: OpenAI]\n\nfirst"),
                        Map.of("type", "image_url", "imageUrl", "https://example.com/image.png"),
                        Map.of("type", "text", "text", "[Provider: OpenAI]\n\nsecond")),
                List.of()));

        List<?> content = (List<?>) sanitized.getContent();
        assertThat(((Map<?, ?>) content.get(0)).get("text")).isEqualTo("first");
        assertThat(content.get(1)).isEqualTo(Map.of("type", "image_url", "imageUrl", "https://example.com/image.png"));
        assertThat(((Map<?, ?>) content.get(2)).get("text")).isEqualTo("second");
    }

    @Test
    void shouldSimplifyAssistantContentUsingLegacySingleMatchRules() {
        String assistantContent = """
                preface
                <boltAction type="file" filePath="src/App.tsx">const app = true;</boltAction>
                <boltAction type="shell">npm test</boltAction>
                <div class=\\"__boltThought__\\">first thought</div>
                <div class=\\"__boltThought__\\">second thought</div>
                <think>first think</think>
                <think>second think</think>
                """;

        ContextMessage sanitized = policy.sanitize(new ContextMessage(
                "assistant-1",
                ContextMessageRole.ASSISTANT,
                assistantContent,
                List.of()));

        String content = (String) sanitized.getContent();
        assertThat(content).contains("<boltAction type=\"file\" filePath=\"src/App.tsx\">\n          ...\n        </boltAction>");
        assertThat(content).contains("<boltAction type=\"shell\">npm test</boltAction>");
        assertThat(content).doesNotContain("first thought");
        assertThat(content).contains("second thought");
        assertThat(content).doesNotContain("first think");
        assertThat(content).contains("<think>second think</think>");
    }
}
