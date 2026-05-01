package com.bolt.workbench.backend.modules.context.contract.parser;

import static org.assertj.core.api.Assertions.assertThat;

import com.bolt.workbench.backend.modules.context.domain.ContextAnnotationSnapshot;
import com.bolt.workbench.backend.modules.context.domain.ContextMessage;
import com.bolt.workbench.backend.modules.context.domain.ContextMessageRole;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LegacyContextAnnotationParserTest {

    private final LegacyContextAnnotationParser parser = new LegacyContextAnnotationParser(new ObjectMapper());

    @Test
    void shouldOnlyReadLastAssistantAnnotationsAndIgnoreInvalidEntries() {
        ContextMessage earlierAssistant = assistantMessage(List.of(
                Map.of("type", "chatSummary", "summary", "older", "chatId", "chat-1")));
        List<Object> lastAnnotations = new ArrayList<>();
        lastAnnotations.add(null);
        lastAnnotations.add("invalid");
        lastAnnotations.add(Map.of("status", "ignored"));
        lastAnnotations.add(Map.of("type", "progress", "label", "summary"));
        lastAnnotations.add(Map.of("type", "chatSummary", "summary", "latest", "chatId", "chat-2"));
        ContextMessage lastAssistant = assistantMessage(lastAnnotations);

        ContextAnnotationSnapshot snapshot = parser.parse(List.of(
                earlierAssistant,
                new ContextMessage("user-1", ContextMessageRole.USER, "hello", List.of()),
                lastAssistant));

        assertThat(snapshot.hasChatSummary()).isTrue();
        assertThat(snapshot.getChatSummary().getSummary()).isEqualTo("latest");
        assertThat(snapshot.getChatSummary().getChatId()).isEqualTo("chat-2");
        assertThat(snapshot.hasCodeContextBuffer()).isFalse();
    }

    @Test
    void shouldStopAtFirstRecognizedContextAnnotation() {
        ContextAnnotationSnapshot summaryFirstSnapshot = parser.parse(List.of(
                assistantMessage(List.of(
                        Map.of("type", "chatSummary", "summary", "latest", "chatId", "chat-2"),
                        Map.of("type", "codeContext", "files", List.of("src/App.tsx"))))));

        ContextAnnotationSnapshot codeFirstSnapshot = parser.parse(List.of(
                assistantMessage(List.of(
                        Map.of("type", "codeContext", "files", List.of("src/App.tsx")),
                        Map.of("type", "chatSummary", "summary", "latest", "chatId", "chat-2")))));

        assertThat(summaryFirstSnapshot.hasChatSummary()).isTrue();
        assertThat(summaryFirstSnapshot.hasCodeContextBuffer()).isFalse();
        assertThat(codeFirstSnapshot.hasCodeContextBuffer()).isTrue();
        assertThat(codeFirstSnapshot.hasChatSummary()).isFalse();
    }

    private ContextMessage assistantMessage(List<Object> annotations) {
        return new ContextMessage("assistant", ContextMessageRole.ASSISTANT, "content", annotations);
    }
}
